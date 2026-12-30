package np.com.manjultamrakar.collector.sync

import kotlin.math.abs
import kotlin.math.round
import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.canvas.Connectors
import np.com.manjultamrakar.collector.model.AddSource
import np.com.manjultamrakar.collector.model.AppearanceChanged
import np.com.manjultamrakar.collector.model.AttributesChanged
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.DocumentRenamed
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementAttributes
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.ElementsTransformed
import np.com.manjultamrakar.collector.model.GroupsChanged
import np.com.manjultamrakar.collector.model.LayersChanged
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LineType
import np.com.manjultamrakar.collector.model.OperationRole
import np.com.manjultamrakar.collector.model.StickerType
import np.com.manjultamrakar.collector.model.TransformChange

fun CanvasOperation.settledOn(state: DocumentState): CanvasOperation {
    val merge = Merge(onlyUntouched = role == OperationRole.UNDO || role == OperationRole.REDO)
    val elements = state.elements
    val settled = when (val p = payload) {
        is ElementsAdded -> {
            val fresh = p.elements.filter { it.id !in elements }
            val isDrawn = role == OperationRole.EDIT && p.source == AddSource.CREATE
            p.copy(elements = if (isDrawn) fresh.map { it.rejoined(elements) } else fresh)
        }
        is ElementsRemoved -> ElementsRemoved(p.elements.mapNotNull { elements[it.id] })
        is ElementsReplaced -> merge.replaced(p, elements)
        is ElementsTransformed -> merge.transformed(p, elements)
        is AttributesChanged -> AttributesChanged(p.changes.mapNotNull { c ->
            val now = elements[c.id]?.attributes ?: return@mapNotNull null
            c.copy(before = now, after = merge.attributes(now, c.before, c.after)).takeIf { it.before != it.after }
        })
        is ContentChanged -> ContentChanged(p.changes.mapNotNull { c ->
            val element = elements[c.id] ?: return@mapNotNull null
            c.copy(before = element.content, after = merge.content(element.type, element.content, c.before, c.after)).takeIf { it.before != it.after }
        })
        is LayersChanged -> LayersChanged(p.changes.mapNotNull { c ->
            val now = elements[c.id]?.z ?: return@mapNotNull null
            c.copy(before = now, after = merge.field(now, c.before, c.after)).takeIf { it.before != it.after }
        })
        is GroupsChanged -> GroupsChanged(p.changes.mapNotNull { c ->
            val now = (elements[c.id] ?: return@mapNotNull null).groupId
            c.copy(before = now, after = merge.field(now, c.before, c.after)).takeIf { it.before != it.after }
        })
        is AppearanceChanged -> state.appearance.let { now ->
            val (cover, coverKind) = merge.field(now.cover to now.coverKind, p.before.cover to p.before.coverKind, p.after.cover to p.after.coverKind)
            AppearanceChanged(
                now,
                now.copy(
                    theme = merge.field(now.theme, p.before.theme, p.after.theme),
                    background = merge.field(now.background, p.before.background, p.after.background),
                    pattern = merge.field(now.pattern, p.before.pattern, p.after.pattern),
                    cover = cover,
                    coverKind = coverKind,
                ),
            )
        }
        is DocumentRenamed -> DocumentRenamed(state.title, merge.field(state.title, p.before, p.after))
    }
    return copy(payload = settled)
}

private class Merge(private val onlyUntouched: Boolean) {
    fun <T> field(now: T, before: T, after: T): T = when {
        after == before -> now
        onlyUntouched && now != before -> now
        else -> after
    }

    fun transform(now: ElementTransform, before: ElementTransform, after: ElementTransform): ElementTransform {
        val (x, y) = field(now.x to now.y, before.x to before.y, after.x to after.y)
        val (width, height) = field(now.width to now.height, before.width to before.height, after.width to after.height)
        return ElementTransform(
            x, y, width, height,
            rotation = field(now.rotation, before.rotation, after.rotation),
            scale = field(now.scale, before.scale, after.scale),
        )
    }

    fun attributes(now: ElementAttributes, before: ElementAttributes, after: ElementAttributes) = ElementAttributes(
        opacity = field(now.opacity, before.opacity, after.opacity),
        visible = field(now.visible, before.visible, after.visible),
        locked = field(now.locked, before.locked, after.locked),
    )

    fun content(type: String, now: JsonObject, before: JsonObject, after: JsonObject): JsonObject {
        val keys = now.keys + before.keys + after.keys
        val (separate, together) = keys.partition { type != StickerType.name || it == STYLE }
        val merged = LinkedHashMap(now)
        for (fields in separate.map(::listOf) + listOf(together)) {
            val chosen = field(fields.map(now::get), fields.map(before::get), fields.map(after::get))
            fields.zip(chosen).forEach { (key, value) -> if (value == null) merged.remove(key) else merged[key] = value }
        }
        return JsonObject(merged)
    }

    fun replaced(p: ElementsReplaced, elements: Map<String, CanvasElement>): ElementsReplaced {
        val old = p.before.associateBy { it.id }
        val new = p.after.mapTo(HashSet()) { it.id }
        val before = ArrayList<CanvasElement>()
        val after = ArrayList<CanvasElement>()
        for (e in p.before) if (e.id !in new) elements[e.id]?.let(before::add)
        for (e in p.after) {
            val now = elements[e.id]
            val was = old[e.id]
            when {
                was == null -> if (now == null) after += e
                now != null -> element(now, was, e).let { if (it != now) { before += now; after += it } }
            }
        }
        return ElementsReplaced(before, after)
    }

    private fun element(now: CanvasElement, before: CanvasElement, after: CanvasElement): CanvasElement {
        val kind = field(now.type to now.schemaVersion, before.type to before.schemaVersion, after.type to after.schemaVersion)
        val content = when {
            kind != now.type to now.schemaVersion -> after.content
            kind != after.type to after.schemaVersion -> now.content
            else -> content(now.type, now.content, before.content, after.content)
        }
        val attributes = attributes(now.attributes, before.attributes, after.attributes)
        val merged = now.copy(
            type = kind.first, schemaVersion = kind.second, content = content,
            transform = transform(now.transform, before.transform, after.transform),
            z = field(now.z, before.z, after.z),
            groupId = field(now.groupId, before.groupId, after.groupId),
            opacity = attributes.opacity, visible = attributes.visible, locked = attributes.locked,
        )
        return if (merged == now) now else merged.copy(modifiedAt = after.modifiedAt)
    }

    fun transformed(p: ElementsTransformed, elements: Map<String, CanvasElement>): ElementsTransformed {
        val stale = HashSet<String>()
        val moved = LinkedHashMap<String, ElementTransform>()
        for (c in p.changes) {
            val now = elements[c.id]?.transform ?: continue
            if (now != c.before) stale += c.id
            moved[c.id] = transform(now, c.before, c.after)
        }
        val joined = elements.values.filter { it.type == LineType.name && !it.locked }.sortedBy { it.id }
        val rejoined = LinkedHashMap<String, ElementTransform>()
        for (line in joined) {
            val content = line.lineContent() ?: continue
            val ends = listOfNotNull(content.startId, content.endId)
            if (line.id !in moved && ends.none { it in moved }) continue
            val needsJoining = when {
                line.id in moved -> line.id in stale || ends.any { it in stale }
                onlyUntouched -> line.isJoined(content, elements)
                else -> true
            }
            if (!needsJoining) continue
            val from = moved[line.id] ?: line.transform
            rejoined[line.id] = from.joinedTo(content) { id -> moved[id] ?: elements[id]?.transform }
        }
        val changes = (moved + rejoined).mapNotNull { (id, after) ->
            TransformChange(id, elements.getValue(id).transform, after).takeIf { it.before != it.after }
        }
        return ElementsTransformed(changes, p.path)
    }
}

private fun CanvasElement.lineContent(): LineContent? =
    if (type != LineType.name) null else (LineType.decode(content, schemaVersion))?.takeIf { it.startId != null || it.endId != null }

private fun CanvasElement.rejoined(elements: Map<String, CanvasElement>): CanvasElement {
    val line = lineContent() ?: return this
    return copy(transform = transform.joinedTo(line) { elements[it]?.transform })
}

private fun CanvasElement.isJoined(line: LineContent, elements: Map<String, CanvasElement>): Boolean {
    val routed = Connectors.route(transform, line) { elements[it]?.transform }
    return routed !== transform && routed.isNear(transform)
}

private fun ElementTransform.joinedTo(line: LineContent, box: (String) -> ElementTransform?): ElementTransform {
    val routed = Connectors.route(this, line, box)
    if (routed === this || routed.isNear(this)) return this
    return routed.copy(
        x = routed.x.stepped(), y = routed.y.stepped(), width = routed.width.stepped(),
        height = routed.height.stepped(), rotation = routed.rotation.stepped(),
    )
}

private fun ElementTransform.isNear(o: ElementTransform) =
    listOf(x - o.x, y - o.y, width - o.width, height - o.height, rotation - o.rotation, scale - o.scale).all { abs(it) <= 2 / STEPS }

private fun Double.stepped() = round(this * STEPS) / STEPS

private const val STEPS = 1024.0
private const val STYLE = "style"
