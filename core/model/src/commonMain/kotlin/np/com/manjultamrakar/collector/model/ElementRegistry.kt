package np.com.manjultamrakar.collector.model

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

interface ElementContent {
    val assetIds: Set<String> get() = emptySet()

    val previewAssetId: String? get() = null

    val previewColor: Long? get() = null
}

class ElementType<T : ElementContent>(
    val name: String,
    val version: Int,
    private val serializer: KSerializer<T>,
    private val migrate: (from: Int, content: JsonObject) -> JsonObject = { _, content -> content },
) {
    fun encode(content: T): JsonObject = CollectorJson.encodeToJsonElement(serializer, content).jsonObject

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

val BuiltInTypes = listOf(PhotoType, StickerType) + CreativeTypes
