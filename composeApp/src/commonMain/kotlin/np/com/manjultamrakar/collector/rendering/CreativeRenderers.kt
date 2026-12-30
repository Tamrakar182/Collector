package np.com.manjultamrakar.collector.rendering

import androidx.compose.material3.toPath
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import np.com.manjultamrakar.collector.editor.luminanceIsDark
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.LineContent
import np.com.manjultamrakar.collector.model.LinkContent
import np.com.manjultamrakar.collector.model.NoteContent
import np.com.manjultamrakar.collector.model.PenKind
import np.com.manjultamrakar.collector.design.polygon
import np.com.manjultamrakar.collector.model.ScrapContent
import np.com.manjultamrakar.collector.model.ShapeContent
import np.com.manjultamrakar.collector.model.ShapeKind
import np.com.manjultamrakar.collector.model.StrokeContent
import np.com.manjultamrakar.collector.model.TapeContent
import np.com.manjultamrakar.collector.model.TapePattern
import np.com.manjultamrakar.collector.model.TextContent
import np.com.manjultamrakar.collector.model.TextVoice

private val DarkInk = Color(0xFF1B1B1F)

fun inkOn(paper: Color) = if (paper.luminanceIsDark()) Color.White else DarkInk

private class Prepared<T>(val width: Float, val height: Float, val value: T)

private inline fun <T> ElementScope.prepare(make: (Float, Float) -> T): T {
    val w = width / unit
    val h = height / unit
    @Suppress("UNCHECKED_CAST")
    val known = prepared as? Prepared<T>
    if (known != null && kotlin.math.abs(known.width - w) <= w * 1e-4f && kotlin.math.abs(known.height - h) <= h * 1e-4f) return known.value
    return make(w, h).also { prepared = Prepared(w, h, it) }
}

private fun ElementScope.tint(color: Long?) = color?.let { Color(it) } ?: ink

private inline fun ElementScope.inWorldUnits(draw: () -> Unit) {
    canvas.save()
    canvas.scale(unit, unit)
    draw()
    canvas.restore()
}

private fun Paint.use(color: Color, alpha: Float) {
    this.color = color
    this.alpha = color.alpha * alpha
}

class WritingRenderer(private val stage: TextStage) : ElementRenderer {
    private val fill = Paint().apply { isAntiAlias = true }
    private var measurer: TextMeasurer? = null

    private fun lay(text: String, style: TextStyle, width: Double): TextLayoutResult? {
        val ready = measurer ?: stage.measurer()?.also { measurer = it } ?: return null
        return stage.lay(ready, text, style, width)
    }

    override fun ElementScope.draw(content: ElementContent) {
        when (content) {
            is NoteContent -> note(content)
            is TextContent -> text(content)
            is LinkContent -> link(content)
            else -> Unit
        }
    }

    private fun ElementScope.text(content: TextContent) {
        val margin = TextStage.marginOf(content)
        val laid = prepare { w, _ -> lay(content.text, stage.style(content), w - 2 * margin) } ?: return
        val background = content.background?.let { Color(it) }
        if (background != null) inWorldUnits {
            val w = width / unit / 2
            val h = height / unit / 2
            fill.use(background, alpha)
            canvas.drawRoundRect(-w, -h, w, h, content.size * .5f, content.size * .5f, fill)
        }
        paint(laid, content.color?.let { Color(it) } ?: background?.let(::inkOn) ?: ink, margin)
    }

    private class Card(val title: TextLayoutResult?, val host: TextLayoutResult?)

    private fun ElementScope.link(content: LinkContent) {
        val card = prepare { w, _ ->
            val room = w - 2 * LINK_MARGIN
            Card(
                stage.lineOf(content.title.ifBlank { content.host }, TextVoice.ROUNDED, 750, 19f, room),
                stage.lineOf(if (content.title.isBlank()) content.url.substringAfter("://") else content.host, TextVoice.NARROW, 600, 14f, room),
            )
        }
        val color = Color(content.color)
        inWorldUnits {
            val w = width / unit / 2
            val h = height / unit / 2
            fill.use(color, alpha)
            canvas.drawRoundRect(-w, -h, w, h, h * .55f, h * .55f, fill)
        }
        val ink = inkOn(color)
        card.title?.let { paint(it, ink, LINK_MARGIN, LINK_TOP) }
        card.host?.let { paint(it, ink.copy(alpha = .7f), LINK_MARGIN, LINK_TOP + 26) }
    }

    private class Paper(val sheet: Path, val fold: Path, val text: TextLayoutResult?)

    private fun ElementScope.note(content: NoteContent) {
        val paper = prepare { w, h ->
            val corner = min(w, h) * .14f
            val sheet = Path().apply {
                moveTo(-w / 2, -h / 2); lineTo(w / 2, -h / 2); lineTo(w / 2, h / 2 - corner); lineTo(w / 2 - corner, h / 2); lineTo(-w / 2, h / 2); close()
            }
            val fold = Path().apply { moveTo(w / 2, h / 2 - corner); lineTo(w / 2 - corner, h / 2); lineTo(w / 2 - corner, h / 2 - corner); close() }
            Paper(sheet, fold, lay(content.text, stage.style(content), w - 2 * TextStage.NOTE_MARGIN))
        }
        val color = Color(content.color)
        inWorldUnits {
            fill.use(color, alpha)
            canvas.drawPath(paper.sheet, fill)
            fill.use(Color.Black.copy(alpha = .16f), alpha)
            canvas.drawPath(paper.fold, fill)
        }
        paper.text?.let { paint(it, inkOn(color), TextStage.NOTE_MARGIN) }
    }

    private fun ElementScope.paint(text: TextLayoutResult, color: Color, margin: Double, top: Double = margin) {
        canvas.save()
        canvas.translate(-width / 2 + margin.toFloat() * unit, -height / 2 + top.toFloat() * unit)
        canvas.scale(unit / TextStage.PRECISION, unit / TextStage.PRECISION)
        text.multiParagraph.paint(canvas, color.copy(alpha = color.alpha * alpha))
        canvas.restore()
    }

    private companion object {
        const val LINK_MARGIN = 20.0
        const val LINK_TOP = 15.0
    }
}

private val Plain = setOf(ShapeKind.RECTANGLE, ShapeKind.ROUNDED, ShapeKind.ELLIPSE, ShapeKind.TRIANGLE)

private fun polygonOf(kind: ShapeKind): RoundedPolygon? = if (kind in Plain) null else kind.polygon

private val naturalRatios = HashMap<ShapeKind, Double>()

fun naturalRatio(kind: ShapeKind): Double = naturalRatios.getOrPut(kind) {
    val polygon = polygonOf(kind) ?: return@getOrPut 1.0
    Morph(polygon, polygon).toPath(0f).getBounds().let { it.width.toDouble() / it.height }
}

fun shapeOutline(kind: ShapeKind): List<Float>? {
    val polygon = polygonOf(kind) ?: return null
    val cubics = Morph(polygon, polygon).asCubics(0f)
    val drawn = cubics.take(1).flatMap { listOf(it.anchor0X, it.anchor0Y) } +
        cubics.flatMap { listOf(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y) }
    val points = drawn.chunked(2).map { (x, y) -> x to y }
    val left = points.minOf { it.first }
    val top = points.minOf { it.second }
    val width = points.maxOf { it.first } - left
    val height = points.maxOf { it.second } - top
    return points.flatMap { (x, y) -> listOf((x - left) / width - .5f, (y - top) / height - .5f) }
}

fun shapePath(kind: ShapeKind, width: Float, height: Float): Path {
    val box = Rect(-width / 2, -height / 2, width / 2, height / 2)
    val polygon = polygonOf(kind)
    if (polygon != null) {
        val path = Morph(polygon, polygon).toPath(0f)
        val b = path.getBounds()
        path.transform(
            Matrix().apply {
                scale(width / b.width, height / b.height)
                translate(-b.center.x, -b.center.y)
            },
        )
        return path
    }
    return Path().apply {
        when (kind) {
            ShapeKind.ROUNDED -> addRoundRect(RoundRect(box, CornerRadius(min(width, height) * .2f)))
            ShapeKind.ELLIPSE -> addOval(box)
            ShapeKind.TRIANGLE -> { moveTo(0f, box.top); lineTo(box.right, box.bottom); lineTo(box.left, box.bottom); close() }
            else -> addRect(box)
        }
    }
}

class ShapeRenderer : ElementRenderer {
    private val fill = Paint().apply { isAntiAlias = true }
    private val line = Paint().apply { isAntiAlias = true; style = PaintingStyle.Stroke; strokeJoin = StrokeJoin.Round }

    override fun ElementScope.draw(content: ElementContent) {
        content as ShapeContent
        val inset = if (content.filled) 0f else content.strokeWidth
        val path = prepare { w, h -> shapePath(content.kind, (w - inset).coerceAtLeast(1f), (h - inset).coerceAtLeast(1f)) }
        val paint = if (content.filled) fill else line
        paint.use(tint(content.color), alpha)
        paint.strokeWidth = content.strokeWidth
        inWorldUnits { canvas.drawPath(path, paint) }
    }
}

class LineRenderer : ElementRenderer {
    private val paint = Paint().apply { isAntiAlias = true; style = PaintingStyle.Stroke; strokeCap = StrokeCap.Round; strokeJoin = StrokeJoin.Round }

    private class Arrow(val shaft: Path, val heads: Path)

    override fun ElementScope.draw(content: ElementContent) {
        content as LineContent
        val arrow = prepare { w, _ ->
            val peak = -2 * content.bend * w
            val shaft = Path().apply { moveTo(-w / 2, 0f); quadraticTo(0f, peak, w / 2, 0f) }
            val heads = Path()
            if (content.endHead) heads.head(Offset(w / 2, 0f), atan2(-peak, w / 2), content.width, w)
            if (content.startHead) heads.head(Offset(-w / 2, 0f), atan2(-peak, -w / 2), content.width, w)
            Arrow(shaft, heads)
        }
        paint.use(tint(content.color), alpha)
        paint.strokeWidth = content.width
        inWorldUnits {
            paint.pathEffect = if (content.dashed) PathEffect.dashPathEffect(floatArrayOf(content.width * 2.5f, content.width * 2.5f)) else null
            canvas.drawPath(arrow.shaft, paint)
            paint.pathEffect = null
            canvas.drawPath(arrow.heads, paint)
        }
    }

    private fun Path.head(tip: Offset, angle: Float, width: Float, length: Float) {
        val reach = min(width * 4, length * .5f)
        fun barb(turn: Double) = Offset(tip.x + reach * cos(angle + turn).toFloat(), tip.y + reach * sin(angle + turn).toFloat())
        val a = barb(PI - .55)
        val b = barb(PI + .55)
        moveTo(a.x, a.y); lineTo(tip.x, tip.y); lineTo(b.x, b.y)
    }
}

class TapeRenderer : ElementRenderer {
    private val fill = Paint().apply { isAntiAlias = true }

    private class Strip(val outline: Path, val marks: Path)

    override fun ElementScope.draw(content: ElementContent) {
        content as TapeContent
        val strip = prepare { w, h -> Strip(tornStrip(w, h), marks(content.pattern, w, h)) }
        val color = Color(content.color)
        inWorldUnits {
            fill.use(color.copy(alpha = if (content.sheer) .78f else 1f), alpha)
            canvas.drawPath(strip.outline, fill)
            if (content.pattern != TapePattern.PLAIN) {
                canvas.save()
                canvas.clipPath(strip.outline)
                fill.use((if (color.luminanceIsDark()) Color.White else DarkInk).copy(alpha = .22f), alpha)
                canvas.drawPath(strip.marks, fill)
                canvas.restore()
            }
        }
    }

    private fun tornStrip(w: Float, h: Float) = Path().apply {
        val teeth = 6
        val depth = min(h * .1f, w * .1f)
        moveTo(-w / 2, -h / 2)
        lineTo(w / 2, -h / 2)
        for (i in 1..teeth * 2) lineTo(w / 2 - if (i % 2 == 1) depth else 0f, -h / 2 + h * i / (teeth * 2))
        lineTo(-w / 2, h / 2)
        for (i in 1..teeth * 2) lineTo(-w / 2 + if (i % 2 == 1) depth else 0f, h / 2 - h * i / (teeth * 2))
        close()
    }

    private fun marks(pattern: TapePattern, w: Float, h: Float) = Path().apply {
        val step = maxOf(h * if (pattern == TapePattern.STRIPES) .5f else .36f, w / MAX_MARKS)
        val columns = (w / step).toInt() + 2
        when (pattern) {
            TapePattern.PLAIN -> Unit
            TapePattern.STRIPES -> for (i in -2..columns) {
                val x = -w / 2 + i * step
                moveTo(x, h / 2); lineTo(x + step / 2, h / 2); lineTo(x + step / 2 + h / 2, -h / 2); lineTo(x + h / 2, -h / 2); close()
            }
            TapePattern.DOTS -> for (i in 0..columns) for (row in 0..1) {
                val at = Offset(-w / 2 + (i + row * .5f) * step, h * (row - .5f) * .44f)
                addOval(Rect(at, h * .1f))
            }
            TapePattern.GRID -> {
                for (i in 0..columns) addRect(Rect(-w / 2 + i * step, -h / 2, -w / 2 + i * step + h * .04f, h / 2))
                for (row in 1..2) addRect(Rect(-w / 2, -h / 2 + row * h / 3, w / 2, -h / 2 + row * h / 3 + h * .04f))
            }
            TapePattern.ZIGZAG -> for (i in 0..columns) for (row in 0..1) {
                val x = -w / 2 + i * step
                val y = h * (row * .46f - .34f)
                moveTo(x, y + h * .18f); lineTo(x + step / 2, y); lineTo(x + step, y + h * .18f)
                lineTo(x + step, y + h * .3f); lineTo(x + step / 2, y + h * .12f); lineTo(x, y + h * .3f); close()
            }
            TapePattern.HEARTS -> for (i in 0..columns) heart(-w / 2 + (i + .5f) * step, h * if (i % 2 == 0) -.2f else .2f, h * .15f)
            TapePattern.STARS -> for (i in 0..columns) star(-w / 2 + (i + .5f) * step, h * if (i % 2 == 0) -.2f else .2f, h * .17f)
            TapePattern.CHECKS -> for (i in 0..columns) for (row in 0..2) {
                if ((i + row) % 2 == 0) addRect(Rect(-w / 2 + i * step, -h / 2 + row * h / 3, -w / 2 + (i + 1) * step, -h / 2 + (row + 1) * h / 3))
            }
        }
    }

    private companion object {
        const val MAX_MARKS = 300
    }
}

class ScrapRenderer : ElementRenderer {
    private val fill = Paint().apply { isAntiAlias = true }
    private val line = Paint().apply { isAntiAlias = true; style = PaintingStyle.Stroke; strokeCap = StrokeCap.Round; strokeJoin = StrokeJoin.Round }

    override fun ElementScope.draw(content: ElementContent) {
        content as ScrapContent
        val art = prepared as? ScrapArt ?: drawScrap(content.kind, Color(content.color)).also { prepared = it }
        canvas.save()
        canvas.scale(width / art.width, height / art.height)
        canvas.translate(-art.width / 2, -art.height / 2)
        for (layer in art.layers) {
            val paint = if (layer.stroke > 0) line else fill
            paint.use(layer.color, alpha)
            paint.strokeWidth = layer.stroke
            canvas.drawPath(layer.path, paint)
        }
        canvas.restore()
    }
}

fun strokePath(count: Int, x: (Int) -> Float, y: (Int) -> Float) = Path().apply {
    if (count == 0) return@apply
    moveTo(x(0), y(0))
    if (count == 1) lineTo(x(0) + .01f, y(0))
    for (i in 1 until count - 1) quadraticTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2)
    if (count > 1) lineTo(x(count - 1), y(count - 1))
}

fun Paint.asPen(pen: PenKind, color: Color, width: Float, alpha: Float) {
    isAntiAlias = true
    style = PaintingStyle.Stroke
    strokeJoin = StrokeJoin.Round
    strokeCap = if (pen == PenKind.PEN) StrokeCap.Round else StrokeCap.Square
    strokeWidth = width
    use(color, if (pen == PenKind.PEN) alpha else alpha * HIGHLIGHT)
}

private const val HIGHLIGHT = .4f

class StrokeRenderer : ElementRenderer {
    private val paint = Paint()

    override fun ElementScope.draw(content: ElementContent) {
        content as StrokeContent
        val path = prepare { _, _ -> strokePath(content.points.size / 2, { content.points[it * 2] }, { content.points[it * 2 + 1] }) }
        paint.asPen(content.pen, tint(content.color), content.width, alpha)
        inWorldUnits { canvas.drawPath(path, paint) }
    }
}
