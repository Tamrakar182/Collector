package com.tamrakar.collector.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

val CollectorJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
}

/** Typed content of an element, decoded from [CanvasElement.content]. */
interface ElementContent {
    /** Assets that must be kept for as long as anything refers to this content. */
    val assetIds: Set<String> get() = emptySet()

    /** One asset that stands for the element when it is only a few pixels across. */
    val previewAssetId: String? get() = null
}

/** What the model must know about one element type. Rendering is registered separately. */
class ElementType<T : ElementContent>(
    val name: String,
    val version: Int,
    private val serializer: KSerializer<T>,
    /** Upgrades content by one schema version; called repeatedly until [version] is reached. */
    private val migrate: (from: Int, content: JsonObject) -> JsonObject = { _, content -> content },
) {
    fun encode(content: T): JsonObject = CollectorJson.encodeToJsonElement(serializer, content).jsonObject

    /** Null when the content was written by a newer schema or is malformed. */
    fun decode(content: JsonObject, from: Int): T? {
        if (from > version || from < 1) return null
        return try {
            var upgraded = content
            for (v in from until version) upgraded = migrate(v, upgraded)
            CollectorJson.decodeFromJsonElement(serializer, upgraded)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

class ElementRegistry(types: List<ElementType<*>>) {
    private val byName = types.associateBy { it.name }

    init {
        require(byName.size == types.size) { "Duplicate element type" }
    }

    operator fun get(type: String): ElementType<*>? = byName[type]

    /** Null for unknown types, which callers must show with a neutral fallback. */
    fun decode(element: CanvasElement): ElementContent? =
        byName[element.type]?.decode(element.content, element.schemaVersion)

    fun assetIds(element: CanvasElement): Set<String> = decode(element)?.assetIds.orEmpty()
}

@Serializable
data class PhotoContent(
    val assetId: String,
    val pixelWidth: Int,
    val pixelHeight: Int,
) : ElementContent {
    override val assetIds get() = setOf(assetId)
    override val previewAssetId get() = assetId
}

val PhotoType = ElementType("photo", version = 1, serializer = PhotoContent.serializer())

/** Every type this version understands. */
val BuiltInTypes = listOf(PhotoType, StickerType)
