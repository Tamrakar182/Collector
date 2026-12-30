package np.com.manjultamrakar.collector.portable

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import np.com.manjultamrakar.collector.model.CanvasElement
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.model.DocumentState
import np.com.manjultamrakar.collector.model.ElementTransform

object PortableFormat {
    const val NAME = "collector"
    const val VERSION = 1
    const val EXTENSION = "collector"
    const val MIME = "application/vnd.np.com.manjultamrakar.collector+zip"

    internal const val MANIFEST = "manifest.json"
    internal const val DOCUMENT = "document.json"
    internal const val PREVIEW = "preview.webp"
    internal const val ASSETS = "assets/"
    internal const val VIEW = "view/"
    internal const val VIEW_INDEX = "view/index.json"
    internal const val HISTORY_START = "history/start.json"
    internal const val HISTORY = "history/operations.jsonl"

    internal val Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    internal val AssetId = Regex("[0-9a-f]{64}")
}

@Serializable
internal data class PortableManifest(
    val format: String,
    val version: Int,
    val app: String = "",
    val elements: Int = 0,
    val assets: Int = 0,
    val operations: Int = 0,
    val originals: Boolean = false,
    val history: Boolean = false,
)

@Serializable
internal data class PortableAsset(val id: String, val mime: String, val width: Int, val height: Int, val bytes: Long)

@Serializable
internal data class PortableElement(
    val id: String,
    val type: String,
    val version: Int,
    val transform: ElementTransform,
    val z: Double,
    val content: JsonObject,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val group: String? = null,
) {
    fun toElement(at: Long) = CanvasElement(id, type, version, transform, z, content, opacity, visible, locked, at, at, group)

    companion object {
        fun of(e: CanvasElement) = PortableElement(e.id, e.type, e.schemaVersion, e.transform, e.z, e.content, e.opacity, e.visible, e.locked, e.groupId)
    }
}

@Serializable
internal data class PortableDocument(
    val title: String,
    val appearance: DocumentAppearance = DocumentAppearance(),
    val elements: List<PortableElement> = emptyList(),
    val assets: List<PortableAsset> = emptyList(),
) {
    fun describes(state: DocumentState) = title == state.title && appearance == state.appearance && elements.size == state.elements.size &&
        elements.all { state.elements[it.id]?.let(PortableElement::of) == it }
}

@Serializable
internal class ViewPicture(val file: String, val insets: List<Float>)

@Serializable
internal class ViewIndex(val pictures: Map<String, ViewPicture>, val outlines: Map<String, List<Float>>, val scraps: Map<String, PortableScrap> = emptyMap())

@Serializable
internal data class PortableStart(val title: String, val appearance: DocumentAppearance = DocumentAppearance())
