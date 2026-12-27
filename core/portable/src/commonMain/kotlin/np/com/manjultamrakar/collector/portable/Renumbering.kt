package np.com.manjultamrakar.collector.portable

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import np.com.manjultamrakar.collector.model.AppearanceChanged
import np.com.manjultamrakar.collector.model.AttributesChanged
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.CanvasOperation
import np.com.manjultamrakar.collector.model.ContentChanged
import np.com.manjultamrakar.collector.model.DocumentRenamed
import np.com.manjultamrakar.collector.model.ElementsAdded
import np.com.manjultamrakar.collector.model.ElementsRemoved
import np.com.manjultamrakar.collector.model.ElementsReplaced
import np.com.manjultamrakar.collector.model.ElementsTransformed
import np.com.manjultamrakar.collector.model.GroupsChanged
import np.com.manjultamrakar.collector.model.LayersChanged
import np.com.manjultamrakar.collector.model.OperationPayload
import np.com.manjultamrakar.collector.model.PhotoType

internal class NamedIds {
    val elements = HashSet<String>()
    val groups = HashSet<String>()

    fun add(e: CanvasElement) {
        elements += e.id
        e.groupId?.let { groups += it }
    }

    fun add(payload: OperationPayload) {
        when (payload) {
            is ElementsAdded -> payload.elements.forEach(::add)
            is ElementsRemoved -> payload.elements.forEach(::add)
            is ElementsReplaced -> (payload.before + payload.after).forEach(::add)
            is GroupsChanged -> payload.changes.forEach { c -> c.before?.let { groups += it }; c.after?.let { groups += it } }
            else -> Unit
        }
    }
}

internal class MovedAsset(val id: String, val width: Int, val height: Int, val isRedrawn: Boolean)

internal class Renumbering(
    private val elements: Map<String, String>,
    private val groups: Map<String, String>,
    private val assets: Map<String, MovedAsset>,
    private val rules: ContentRules,
    private val hidesStrangers: Boolean,
    private val titled: (String) -> String = { it },
) {
    private val types = HashMap<String, CanvasElement>()

    fun element(e: CanvasElement) = e.copy(
        id = elements.getValue(e.id), groupId = e.groupId?.let(groups::getValue), content = content(e, e.content), contributorId = null, metadata = emptyMap(),
    )

    fun payload(p: OperationPayload): OperationPayload = when (p) {
        is ElementsAdded -> { remember(p.elements); p.copy(elements = p.elements.map(::element)) }
        is ElementsRemoved -> p.copy(elements = p.elements.map(::element))
        is ElementsReplaced -> { remember(p.after); ElementsReplaced(p.before.map(::element), p.after.map(::element)) }
        is ContentChanged -> ContentChanged(p.changes.map { c ->
            val owner = types.getValue(c.id)
            c.copy(id = elements.getValue(c.id), before = content(owner, c.before), after = content(owner, c.after))
        })
        is ElementsTransformed -> p.copy(changes = p.changes.map { it.copy(id = elements.getValue(it.id)) })
        is AttributesChanged -> p.copy(changes = p.changes.map { it.copy(id = elements.getValue(it.id)) })
        is LayersChanged -> p.copy(changes = p.changes.map { it.copy(id = elements.getValue(it.id)) })
        is GroupsChanged -> p.copy(changes = p.changes.map { c ->
            c.copy(id = elements.getValue(c.id), before = c.before?.let(groups::getValue), after = c.after?.let(groups::getValue))
        })
        is DocumentRenamed -> DocumentRenamed(titled(p.before), titled(p.after))
        is AppearanceChanged -> p
    }

    fun operation(op: CanvasOperation, id: String, documentId: String, actorId: String, number: Long, timestamp: Long, targetId: String?, assetIds: Set<String>) =
        op.copy(
            id = id, documentId = documentId, actorId = actorId, lamport = number, timestamp = timestamp,
            payload = payload(op.payload), targetId = targetId, assetIds = assetIds,
        )

    private fun remember(added: List<CanvasElement>) = added.forEach { types[it.id] = it }

    private fun content(owner: CanvasElement, content: JsonObject): JsonObject {
        val known = rules.knows(owner.type, owner.schemaVersion)
        val moved = renumber(content, known) as JsonObject
        if (!known || owner.type != PhotoType.name) return moved
        val photo = PhotoType.decode(content, owner.schemaVersion)?.let { assets[it.assetId] }?.takeIf { it.isRedrawn } ?: return moved
        return JsonObject(moved + mapOf("pixelWidth" to JsonPrimitive(photo.width), "pixelHeight" to JsonPrimitive(photo.height)))
    }

    private fun moved(id: String) = elements[id] ?: assets[id]?.id

    private fun renumber(json: JsonElement, known: Boolean): JsonElement = when (json) {
        is JsonPrimitive -> json
        is JsonArray -> JsonArray(json.map { renumber(it, known) })
        is JsonObject -> {
            val out = LinkedHashMap<String, JsonElement>()
            for ((key, value) in json) {
                if (ContentRules.isReference(key) && value is JsonPrimitive && value.isString) {
                    val next = moved(value.content)
                    if (next != null) out[key] = JsonPrimitive(next) else if (!known) out[key] = if (hidesStrangers) JsonPrimitive("") else value
                } else if (ContentRules.isReferenceList(key) && value is JsonArray) {
                    out[key] = JsonArray(value.mapNotNull { item ->
                        if (item is JsonPrimitive && item.isString) moved(item.content)?.let(::JsonPrimitive) ?: item.takeIf { !known && !hidesStrangers } else item
                    })
                } else {
                    out[key] = renumber(value, known)
                }
            }
            JsonObject(out)
        }
    }

    companion object {
        fun numbered(ids: Collection<String>, prefix: String): Map<String, String> =
            ids.sorted().withIndex().associate { (i, id) -> id to prefix + (i + 1).toString().padStart(6, '0') }

        fun fresh(ids: Collection<String>, newId: () -> String): Map<String, String> = ids.sorted().zip(List(ids.size) { newId() }.sorted()).toMap()
    }
}
