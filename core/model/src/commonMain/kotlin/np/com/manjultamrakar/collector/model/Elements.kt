package np.com.manjultamrakar.collector.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class ElementTransform(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val rotation: Double = 0.0,
    val scale: Double = 1.0,
) {
    val scaledWidth get() = width * scale
    val scaledHeight get() = height * scale
}

@Serializable
data class CanvasElement(
    val id: String,
    val type: String,
    val schemaVersion: Int,
    val transform: ElementTransform,
    val z: Double,
    val content: JsonObject,
    val opacity: Float = 1f,
    val visible: Boolean = true,
    val locked: Boolean = false,
    val createdAt: Long,
    val modifiedAt: Long,
    val groupId: String? = null,
    val contributorId: String? = null,
    val metadata: Map<String, String> = emptyMap(),
) {
    val attributes get() = ElementAttributes(opacity, visible, locked)

    companion object {
        val DrawOrder: Comparator<CanvasElement> = Comparator { a, b ->
            val byZ = a.z.compareTo(b.z)
            if (byZ != 0) byZ else a.id.compareTo(b.id)
        }
    }
}

@Serializable
data class ElementAttributes(val opacity: Float, val visible: Boolean, val locked: Boolean)

@Serializable
enum class CanvasPattern { DOTS, GRID, LINES, NONE }

@Serializable
enum class CoverShape { COOKIE, CLOVER, FLOWER, SUNNY, SQUIRCLE, ARCH, PILL, GEM }

@Serializable
data class DocumentAppearance(
    val theme: String = "tangerine",
    val background: Long? = null,
    val pattern: CanvasPattern = CanvasPattern.DOTS,
    val cover: CoverShape = CoverShape.COOKIE,
)
