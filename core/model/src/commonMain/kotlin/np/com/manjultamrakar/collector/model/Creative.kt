package np.com.manjultamrakar.collector.model

import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class TextVoice { PLAIN, ROUNDED, WIDE, NARROW }

@Serializable
enum class TextPlacement { START, CENTER, END }

@Serializable
data class TextContent(
    val text: String,
    val size: Float = 28f,
    val weight: Int = 700,
    val voice: TextVoice = TextVoice.ROUNDED,
    val placement: TextPlacement = TextPlacement.CENTER,
    val color: Long? = null,
    val background: Long? = null,
) : ElementContent {
    override val previewColor get() = background ?: color
}

@Serializable
data class NoteContent(
    val text: String,
    val color: Long = 0xFFFFE08A,
    val size: Float = 20f,
    val voice: TextVoice = TextVoice.ROUNDED,
    val placement: TextPlacement = TextPlacement.START,
) : ElementContent {
    override val previewColor get() = color
}

@Serializable
enum class ShapeKind { RECTANGLE, ROUNDED, ELLIPSE, TRIANGLE, STAR, HEART, COOKIE, CLOVER, FLOWER, SUNNY, ARCH, GEM }

@Serializable
data class ShapeContent(
    val kind: ShapeKind,
    val color: Long? = null,
    val filled: Boolean = true,
    val strokeWidth: Float = 6f,
) : ElementContent {
    override val previewColor get() = color
}

@Serializable
data class LineContent(
    val color: Long? = null,
    val width: Float = 5f,
    val startHead: Boolean = false,
    val endHead: Boolean = true,
    val dashed: Boolean = false,
    val bend: Float = 0f,
    val startId: String? = null,
    val endId: String? = null,
) : ElementContent {
    override val previewColor get() = color

    fun heightFor(length: Double): Double = maxOf(width * HEAD_WIDTHS, 2 * abs(bend) * length + width * 2)

    companion object {
        const val HEAD_WIDTHS = 5.0
    }
}

@Serializable
enum class TapePattern { PLAIN, STRIPES, DOTS, CHECKS }

@Serializable
data class TapeContent(
    val color: Long = 0xFFFFD166,
    val pattern: TapePattern = TapePattern.STRIPES,
    val sheer: Boolean = true,
) : ElementContent {
    override val previewColor get() = color
}

@Serializable
enum class PenKind { PEN, HIGHLIGHTER }

@Serializable
data class StrokeContent(
    val points: List<Float>,
    val pen: PenKind = PenKind.PEN,
    val color: Long? = null,
    val width: Float = 4f,
) : ElementContent {
    override val previewColor get() = color
}

@Serializable
data class LinkContent(
    val url: String,
    val title: String = "",
    val color: Long = 0xFFBFE3F2,
) : ElementContent {
    override val previewColor get() = color

    val host get() = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@').removePrefix("www.")

    companion object {
        const val MAX_URL = 2_000

        fun addressOf(typed: String): String? {
            val trimmed = typed.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_URL || trimmed.any { it.isWhitespace() || it.isISOControl() }) return null
            val scheme = trimmed.substringBefore("://", "")
            val full = if (scheme.isEmpty()) "https://$trimmed" else trimmed
            if (scheme.isNotEmpty() && scheme.lowercase() !in setOf("http", "https")) return null
            return full.takeIf { url -> LinkContent(url).host.let { '.' in it.trim('.') && !it.startsWith(':') } }
        }
    }
}

val TextType = ElementType("text", version = 1, serializer = TextContent.serializer())
val NoteType = ElementType("note", version = 1, serializer = NoteContent.serializer())
val ShapeType = ElementType("shape", version = 1, serializer = ShapeContent.serializer())
val LineType = ElementType("line", version = 1, serializer = LineContent.serializer())
val TapeType = ElementType("tape", version = 1, serializer = TapeContent.serializer())
val StrokeType = ElementType("stroke", version = 1, serializer = StrokeContent.serializer())

val LinkType = ElementType("link", version = 1, serializer = LinkContent.serializer())

val CreativeTypes = listOf(TextType, NoteType, ShapeType, LineType, TapeType, StrokeType, LinkType)

class EncodedContent(val type: ElementType<*>, val json: JsonObject)

fun encodeCreative(content: ElementContent): EncodedContent? = when (content) {
    is TextContent -> EncodedContent(TextType, TextType.encode(content))
    is NoteContent -> EncodedContent(NoteType, NoteType.encode(content))
    is ShapeContent -> EncodedContent(ShapeType, ShapeType.encode(content))
    is LineContent -> EncodedContent(LineType, LineType.encode(content))
    is TapeContent -> EncodedContent(TapeType, TapeType.encode(content))
    is StrokeContent -> EncodedContent(StrokeType, StrokeType.encode(content))
    is LinkContent -> EncodedContent(LinkType, LinkType.encode(content))
    else -> null
}
