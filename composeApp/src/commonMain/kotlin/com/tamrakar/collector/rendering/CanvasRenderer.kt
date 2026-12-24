package com.tamrakar.collector.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.tamrakar.collector.canvas.Camera
import com.tamrakar.collector.canvas.GridScale
import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.CanvasPattern
import com.tamrakar.collector.model.ElementContent
import com.tamrakar.collector.model.ElementRegistry
import com.tamrakar.collector.model.ElementTransform
import com.tamrakar.collector.model.PhotoContent
import com.tamrakar.collector.model.PhotoType
import com.tamrakar.collector.model.StickerContent
import com.tamrakar.collector.model.StickerType
import kotlin.math.max
import kotlin.math.min

/** What a renderer may use while drawing one element. Reused between elements; do not keep it. */
class ElementScope(
    val canvas: Canvas,
    val images: (assetId: String, pixels: Float) -> ImageBitmap?,
    val placeholder: Color,
    val outline: Color,
) {
    var width = 0f
        internal set
    var height = 0f
        internal set
    var alpha = 1f
        internal set
}

/** Draws one element type, centred on the origin, at `width` by `height` pixels. */
interface ElementRenderer {
    fun ElementScope.draw(content: ElementContent)
}

class PhotoRenderer : ElementRenderer {
    private val paint = Paint().apply { filterQuality = FilterQuality.Medium; isAntiAlias = true }
    private val empty = Paint()

    override fun ElementScope.draw(content: ElementContent) {
        content as PhotoContent
        val image = images(content.assetId, max(width, height))
        if (image == null) {
            empty.color = placeholder
            empty.alpha = placeholder.alpha * alpha
            canvas.drawRect(-width / 2, -height / 2, width / 2, height / 2, empty)
            return
        }
        paint.alpha = alpha
        // Scaling the canvas instead of rounding a destination rectangle keeps slow zooms smooth.
        canvas.save()
        canvas.translate(-width / 2, -height / 2)
        canvas.scale(width / image.width, height / image.height)
        val size = IntSize(image.width, image.height)
        canvas.drawImageRect(image, IntOffset.Zero, size, IntOffset.Zero, size, paint)
        canvas.restore()
    }
}

/** Draws the finished picture, which reaches past the element's box by its outline and shadow. */
class StickerRenderer : ElementRenderer {
    private val paint = Paint().apply { filterQuality = FilterQuality.Medium; isAntiAlias = true }

    override fun ElementScope.draw(content: ElementContent) {
        content as StickerContent
        val side = max(width, height)
        val i = content.insets
        val w = width + (i.left + i.right) * side
        val h = height + (i.top + i.bottom) * side
        val picture = images(content.pictureId, max(w, h))
        // While a new style is being made the bare cutout stands in, so it never disappears.
        val image = picture ?: images(content.cutId, side) ?: return
        paint.alpha = alpha
        canvas.save()
        if (picture != null) {
            canvas.translate(-width / 2 - i.left * side, -height / 2 - i.top * side)
            canvas.scale(w / image.width, h / image.height)
        } else {
            canvas.translate(-width / 2, -height / 2)
            canvas.scale(width / image.width, height / image.height)
        }
        val size = IntSize(image.width, image.height)
        canvas.drawImageRect(image, IntOffset.Zero, size, IntOffset.Zero, size, paint)
        canvas.restore()
    }
}

/** One of each, for a renderer of its own: they hold paints and are not shared between threads. */
fun builtInRenderers(): Map<String, ElementRenderer> = mapOf(PhotoType.name to PhotoRenderer(), StickerType.name to StickerRenderer())

/** Stands in for types this version does not know. The element itself is kept intact. */
private object UnknownRenderer {
    private val fill = Paint()
    private val line = Paint().apply { style = PaintingStyle.Stroke; isAntiAlias = true }

    fun draw(scope: ElementScope) = with(scope) {
        val r = min(width, height) * .12f
        fill.color = placeholder
        fill.alpha = placeholder.alpha * alpha
        line.color = outline
        line.alpha = outline.alpha * alpha
        line.strokeWidth = (min(width, height) * .02f).coerceIn(1f, 6f)
        canvas.drawRoundRect(-width / 2, -height / 2, width / 2, height / 2, r, r, fill)
        if (min(width, height) > 24) canvas.drawRoundRect(-width / 2, -height / 2, width / 2, height / 2, r, r, line)
    }
}

/** Shared by the editor and by covers, so a preview cannot disagree with the canvas. */
class CanvasRenderer(
    private val registry: ElementRegistry,
    private val renderers: Map<String, ElementRenderer>,
) {
    /** Decoded content by element instance; entries go stale when the element changes. */
    private val decoded = HashMap<String, Pair<CanvasElement, ElementContent?>>()

    private fun content(element: CanvasElement): ElementContent? {
        val known = decoded[element.id]
        if (known != null && known.first.content === element.content) return known.second
        if (decoded.size > 20_000) decoded.clear()
        return registry.decode(element).also { decoded[element.id] = element to it }
    }

    fun drawElement(
        scope: ElementScope,
        camera: Camera,
        element: CanvasElement,
        transform: ElementTransform = element.transform,
        pop: Float = 1f,
        lift: Float = 0f,
    ) {
        val canvas = scope.canvas
        val zoom = camera.zoom * transform.scale * pop
        scope.width = (transform.width * zoom).toFloat()
        scope.height = (transform.height * zoom).toFloat()
        if (scope.width < .5f && scope.height < .5f) return
        scope.alpha = element.opacity * min(1f, pop)
        if (lift == 0f && max(scope.width, scope.height) < TINY) return speck(scope, camera, element, transform)
        canvas.save()
        canvas.translate(camera.screenX(transform.x).toFloat(), camera.screenY(transform.y).toFloat())
        if (transform.rotation != 0.0) canvas.rotate(transform.rotation.toFloat())
        val renderer = renderers[element.type]
        val content = if (renderer != null) content(element) else null
        // A rectangular shadow would give away the box around a cutout.
        if (lift > 0 && content !is StickerContent) shadow(scope, lift)
        if (renderer != null && content != null) with(renderer) { scope.draw(content) } else UnknownRenderer.draw(scope)
        canvas.restore()
    }

    private val speckPaint = Paint().apply { isAntiAlias = false; filterQuality = FilterQuality.Low }

    /**
     * Level of detail for things a few pixels across, which is when thousands can be on screen at
     * once: no rotation, outline, clipping or canvas state, none of which would be visible.
     */
    private fun speck(scope: ElementScope, camera: Camera, element: CanvasElement, transform: ElementTransform) {
        val w = scope.width
        val h = scope.height
        val left = camera.screenX(transform.x).toFloat() - w / 2
        val top = camera.screenY(transform.y).toFloat() - h / 2
        val image = content(element)?.previewAssetId?.let { scope.images(it, TINY) }
        if (image == null) {
            speckPaint.color = scope.placeholder
            speckPaint.alpha = min(1f, scope.placeholder.alpha * 2) * scope.alpha
            scope.canvas.drawRect(left, top, left + w, top + h, speckPaint)
        } else {
            speckPaint.color = Color.Black
            speckPaint.alpha = scope.alpha
            scope.canvas.drawImageRect(
                image, IntOffset.Zero, IntSize(image.width, image.height),
                IntOffset(left.toInt(), top.toInt()), IntSize(max(1, w.toInt()), max(1, h.toInt())), speckPaint,
            )
        }
    }

    private companion object {
        /** Pixels. */
        const val TINY = 14f
    }

    private val shadowPaint = Paint().apply { isAntiAlias = true }

    /** A few stacked soft rectangles; far cheaper than a blur and only used for what is held. */
    private fun shadow(scope: ElementScope, lift: Float) = with(scope) {
        for (i in 1..4) {
            val spread = i * 4f * lift
            shadowPaint.color = Color.Black.copy(alpha = .055f * lift)
            canvas.drawRoundRect(
                -width / 2 - spread, -height / 2 - spread * .4f, width / 2 + spread, height / 2 + spread * 1.6f,
                spread * 1.5f, spread * 1.5f, shadowPaint,
            )
        }
    }
}

/** Background pattern. Draws only what fits on screen, whatever the zoom. */
fun DrawScope.drawPattern(camera: Camera, pattern: CanvasPattern, color: Color, density: Float) {
    if (pattern == CanvasPattern.NONE || !camera.hasViewport) return
    val g = GridScale.of(camera, base = 32.0, minStep = 22.0 * density)
    val step = g.step.toFloat()
    val columns = (size.width / step).toInt() + 2
    val rows = (size.height / step).toInt() + 2
    val minor = color.copy(alpha = color.alpha * g.minorAlpha)
    fun major(i: Int, first: Boolean) = (i % 2 == 0) == first
    when (pattern) {
        CanvasPattern.DOTS -> {
            val big = ArrayList<Offset>(columns * rows / 4 + 1)
            val small = ArrayList<Offset>(columns * rows)
            for (r in 0..rows) for (c in 0..columns) {
                val p = Offset(g.startX.toFloat() + c * step, g.startY.toFloat() + r * step)
                if (major(c, g.firstColumnIsMajor) && major(r, g.firstRowIsMajor)) big += p else small += p
            }
            drawDots(big, color, density)
            drawDots(small, minor, density)
        }
        else -> {
            if (pattern == CanvasPattern.GRID) for (c in 0..columns) {
                val x = g.startX.toFloat() + c * step
                drawLine(if (major(c, g.firstColumnIsMajor)) color else minor, Offset(x, 0f), Offset(x, size.height), density * .75f)
            }
            for (r in 0..rows) {
                val y = g.startY.toFloat() + r * step
                drawLine(if (major(r, g.firstRowIsMajor)) color else minor, Offset(0f, y), Offset(size.width, y), density * .75f)
            }
        }
    }
}

private fun DrawScope.drawDots(at: List<Offset>, color: Color, density: Float) =
    drawPoints(at, androidx.compose.ui.graphics.PointMode.Points, color, density * 2.4f, androidx.compose.ui.graphics.StrokeCap.Round)
