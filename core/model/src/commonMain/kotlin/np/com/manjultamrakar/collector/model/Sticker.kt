package np.com.manjultamrakar.collector.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
enum class StickerFinish { NONE, OUTLINE, POLAROID, MONO, PIXEL, HALFTONE, STAMP, PATTERN, HOLO }

@Serializable
data class StickerStyle(
    val finish: StickerFinish = StickerFinish.NONE,
    val color: Long = 0xFFFFFFFF,
    val width: Float = .4f,
    val shadow: Float = 0f,
) {
    val hasColor get() = finish in Colored
    val hasWidth get() = finish in Bordered

    val thickness get() = if (hasWidth) .008f + .052f * width.coerceIn(0f, 1f) else 0f

    val insets: StyleInsets get() {
        val glow = if (shadow > 0f) SHADOW_REACH else 0f
        return when (finish) {
            StickerFinish.POLAROID -> StyleInsets(.12f + glow, .12f + glow, .12f + glow, .28f + glow)
            StickerFinish.STAMP -> StyleInsets(.14f + glow, .14f + glow, .14f + glow, .14f + glow)
            else -> (thickness + glow + .004f).let { StyleInsets(it, it, it, it) }
        }
    }

    val key: String get() = listOf(
        finish.name.lowercase(),
        if (hasColor) color.toString(16) else "0",
        if (hasWidth) (width * 100).toInt() else 0,
        (shadow * 100).toInt(),
    ).joinToString("_")

    val isPlain get() = finish == StickerFinish.NONE && shadow <= 0f

    companion object {
        fun ofKey(key: String): StickerStyle? {
            val (finish, color, width, shadow) = key.split('_').takeIf { it.size == 4 } ?: return null
            return StickerStyle(
                StickerFinish.entries.firstOrNull { it.name.lowercase() == finish } ?: return null,
                color.toLongOrNull(16) ?: return null,
                (width.toIntOrNull() ?: return null) / 100f,
                (shadow.toIntOrNull() ?: return null) / 100f,
            )
        }

        const val SHADOW_REACH = .07f
        private val Bordered = setOf(StickerFinish.OUTLINE, StickerFinish.PATTERN, StickerFinish.HOLO)
        private val Colored = setOf(StickerFinish.OUTLINE, StickerFinish.PATTERN, StickerFinish.POLAROID, StickerFinish.STAMP)
    }
}

data class StyleInsets(val left: Float, val top: Float, val right: Float, val bottom: Float)

@Serializable
data class CropRect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val height get() = bottom - top
}

@Serializable
data class StickerContent(
    val cutId: String,
    val cutWidth: Int,
    val cutHeight: Int,
    val sourceId: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val maskId: String,
    val crop: CropRect,
    val refined: Boolean = true,
    val style: StickerStyle = StickerStyle(),
) : ElementContent {
    override val assetIds get() = setOf(cutId, sourceId, maskId)
    override val previewAssetId get() = cutId

    @Transient val pictureId = if (style.isPlain) cutId else "$cutId~${style.key}"

    val isOnItsOwn get() = sourceId == cutId

    fun onItsOwn() = copy(
        sourceId = cutId, sourceWidth = cutWidth, sourceHeight = cutHeight,
        maskId = cutId, crop = CropRect(0.0, 0.0, 1.0, 1.0), refined = false,
    )

    @Transient val insets = if (style.isPlain) StyleInsets(0f, 0f, 0f, 0f) else style.insets
}

val StickerType = ElementType("sticker", version = 1, serializer = StickerContent.serializer())

fun ElementTransform.cropped(crop: CropRect): ElementTransform {
    val dx = ((crop.left + crop.right) / 2 - .5) * width * scale
    val dy = ((crop.top + crop.bottom) / 2 - .5) * height * scale
    val (rx, ry) = rotated(dx, dy, rotation)
    return copy(x = x + rx, y = y + ry, width = width * crop.width, height = height * crop.height)
}

fun ElementTransform.uncropped(crop: CropRect): ElementTransform {
    val w = width / crop.width
    val h = height / crop.height
    val dx = ((crop.left + crop.right) / 2 - .5) * w * scale
    val dy = ((crop.top + crop.bottom) / 2 - .5) * h * scale
    val (rx, ry) = rotated(dx, dy, rotation)
    return copy(x = x - rx, y = y - ry, width = w, height = h)
}

private fun rotated(x: Double, y: Double, degrees: Double): Pair<Double, Double> {
    val a = degrees * kotlin.math.PI / 180
    val c = kotlin.math.cos(a)
    val s = kotlin.math.sin(a)
    return x * c - y * s to x * s + y * c
}
