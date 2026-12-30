package np.com.manjultamrakar.collector.rendering

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import np.com.manjultamrakar.collector.editor.luminanceIsDark
import np.com.manjultamrakar.collector.model.ScrapKind

class ScrapLayer(val path: Path, val color: Color, val stroke: Float)

class ScrapArt(val width: Float, val height: Float, val layers: List<ScrapLayer>)

enum class ScrapShelf(val label: String, val kinds: List<ScrapKind>) {
    PAPER("Paper", listOf(ScrapKind.TORN_PAPER, ScrapKind.NOTEBOOK_PAGE, ScrapKind.GRID_PAPER, ScrapKind.TAG, ScrapKind.TICKET, ScrapKind.LABEL, ScrapKind.ENVELOPE, ScrapKind.SPEECH_BUBBLE)),
    FRAMES("Frames and lace", listOf(ScrapKind.INSTANT_FRAME, ScrapKind.FILM_STRIP, ScrapKind.POSTAGE, ScrapKind.PHOTO_CORNER, ScrapKind.DOILY, ScrapKind.LACE)),
    FASTENERS("Pins and seals", listOf(ScrapKind.PAPERCLIP, ScrapKind.PUSHPIN, ScrapKind.STAPLE, ScrapKind.SAFETY_PIN, ScrapKind.BUTTON, ScrapKind.WAX_SEAL, ScrapKind.POSTMARK)),
    TRIMS("Trims", listOf(ScrapKind.BOW, ScrapKind.BUNTING, ScrapKind.SPARKLES, ScrapKind.HEARTS, ScrapKind.DAISY, ScrapKind.SPRIG, ScrapKind.BUTTERFLY, ScrapKind.CLOUD, ScrapKind.RAINBOW)),
}

val ScrapKind.usualColor: Long
    get() = when (this) {
        ScrapKind.TORN_PAPER -> 0xFFE8D5B5
        ScrapKind.NOTEBOOK_PAGE, ScrapKind.INSTANT_FRAME, ScrapKind.DOILY, ScrapKind.LACE, ScrapKind.DAISY, ScrapKind.CLOUD -> 0xFFFFFFFF
        ScrapKind.GRID_PAPER -> 0xFFFFF6E5
        ScrapKind.TAG -> 0xFFD9B382
        ScrapKind.TICKET -> 0xFFFFC2DC
        ScrapKind.LABEL, ScrapKind.WAX_SEAL, ScrapKind.PUSHPIN, ScrapKind.HEARTS -> 0xFFE5484D
        ScrapKind.ENVELOPE -> 0xFFBFE3F2
        ScrapKind.SPEECH_BUBBLE, ScrapKind.BUTTON -> 0xFFA8DADC
        ScrapKind.FILM_STRIP, ScrapKind.PHOTO_CORNER -> 0xFF2B2B30
        ScrapKind.POSTAGE -> 0xFFFFF6E5
        ScrapKind.PAPERCLIP, ScrapKind.STAPLE, ScrapKind.SAFETY_PIN -> 0xFF9AA3AE
        ScrapKind.POSTMARK -> 0xFF3E63DD
        ScrapKind.BOW -> 0xFFFF7AB6
        ScrapKind.BUNTING, ScrapKind.RAINBOW -> 0xFFFF8A3D
        ScrapKind.SPARKLES -> 0xFFFFD166
        ScrapKind.SPRIG -> 0xFF46A758
        ScrapKind.BUTTERFLY -> 0xFF8E4EC6
    }

private class Sketch(val w: Float, val h: Float, val base: Color) {
    val layers = ArrayList<ScrapLayer>()
    val dark = lerp(base, Color.Black, .22f)
    val light = lerp(base, Color.White, .45f)
    val mark = (if (base.luminanceIsDark()) Color.White else Color(0xFF1B1B1F)).copy(alpha = .28f)

    fun fill(color: Color, path: Path) { layers += ScrapLayer(path, color, 0f) }
    fun fill(color: Color, build: Path.() -> Unit) = fill(color, Path().apply(build))
    fun line(color: Color, width: Float, build: Path.() -> Unit) { layers += ScrapLayer(Path().apply(build), color, width) }
}

private fun Path.oval(x: Float, y: Float, rx: Float, ry: Float = rx) = addOval(Rect(x - rx, y - ry, x + rx, y + ry))
private fun Path.box(left: Float, top: Float, right: Float, bottom: Float, corner: Float = 0f) = addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(corner)))
private fun Path.poly(vararg at: Float) {
    moveTo(at[0], at[1])
    for (i in 2 until at.size step 2) lineTo(at[i], at[i + 1])
    close()
}

private infix fun Path.without(holes: Path) = Path.combine(PathOperation.Difference, this, holes)
private infix fun Path.with(more: Path) = Path.combine(PathOperation.Union, this, more)
private fun path(build: Path.() -> Unit) = Path().apply(build)

private fun Path.turned(degrees: Float, x: Float, y: Float) = apply {
    transform(Matrix().apply { translate(x, y); rotateZ(degrees); translate(-x, -y) })
}

private fun Path.mirrored(axis: Float) = path {
    addPath(this@mirrored)
    transform(Matrix().apply { translate(axis, 0f); scale(-1f, 1f); translate(-axis, 0f) })
}

private fun around(x: Float, y: Float, radius: Float, degrees: Double) =
    Offset(x + radius * cos(degrees * PI / 180).toFloat(), y + radius * sin(degrees * PI / 180).toFloat())

internal fun Path.heart(x: Float, y: Float, r: Float) {
    moveTo(x, y + r * .9f)
    cubicTo(x - r * 1.5f, y - r * .1f, x - r * .8f, y - r * 1.2f, x, y - r * .4f)
    cubicTo(x + r * .8f, y - r * 1.2f, x + r * 1.5f, y - r * .1f, x, y + r * .9f)
    close()
}

internal fun Path.star(x: Float, y: Float, r: Float) {
    for (i in 0 until 10) {
        val at = around(x, y, if (i % 2 == 0) r else r * .45f, i * 36.0 - 90)
        if (i == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
    }
    close()
}

private fun Path.sparkle(x: Float, y: Float, r: Float) {
    val k = r * .12f
    moveTo(x, y - r)
    quadraticTo(x + k, y - k, x + r * .75f, y)
    quadraticTo(x + k, y + k, x, y + r)
    quadraticTo(x - k, y + k, x - r * .75f, y)
    quadraticTo(x - k, y - k, x, y - r)
    close()
}

private fun scalloped(x: Float, y: Float, radius: Float, bumps: Int, bump: Float): Path {
    var whole = path { oval(x, y, radius) }
    for (i in 0 until bumps) {
        val at = around(x, y, radius, i * 360.0 / bumps)
        whole = whole with path { oval(at.x, at.y, bump) }
    }
    return whole
}

private fun perforated(w: Float, h: Float, tooth: Float): Path {
    val holes = path {
        val across = (w / (tooth * 2.6f)).toInt()
        val down = (h / (tooth * 2.6f)).toInt()
        for (i in 0..across) for (y in listOf(0f, h)) oval(w * i / across, y, tooth)
        for (i in 1 until down) for (x in listOf(0f, w)) oval(x, h * i / down, tooth)
    }
    return path { box(0f, 0f, w, h) } without holes
}

fun drawScrap(kind: ScrapKind, color: Color): ScrapArt = when (kind) {
    ScrapKind.TORN_PAPER -> sketch(200f, 150f, color) {
        val random = Random(7)
        fun sheet(top: Float, bottom: Float, rough: Float) = path {
            moveTo(4f, top)
            for (i in 1..24) lineTo(4f + 192f * i / 24, top + random.nextFloat() * rough)
            lineTo(196f, bottom)
            for (i in 1..24) lineTo(196f - 192f * i / 24, bottom - random.nextFloat() * rough)
            close()
        }
        fill(light, sheet(2f, 148f, 9f))
        fill(base, sheet(12f, 138f, 7f))
    }
    ScrapKind.NOTEBOOK_PAGE -> sketch(160f, 200f, color) {
        fill(base, path { box(0f, 0f, 160f, 200f, 6f) } without path { for (i in 0..7) oval(17f + i * 18f, 13f, 5f) })
        line(Color(0xFF7FB2E5), 1.5f) { for (i in 0..8) { moveTo(0f, 42f + i * 18f); lineTo(160f, 42f + i * 18f) } }
        line(Color(0xFFF08A8A), 1.5f) { moveTo(28f, 26f); lineTo(28f, 200f) }
    }
    ScrapKind.GRID_PAPER -> sketch(160f, 160f, color) {
        fill(base) { box(0f, 0f, 160f, 160f, 3f) }
        line(mark, 1f) { for (i in 1..9) { moveTo(i * 16f, 0f); lineTo(i * 16f, 160f); moveTo(0f, i * 16f); lineTo(160f, i * 16f) } }
    }
    ScrapKind.TAG -> sketch(110f, 200f, color) {
        line(lerp(base, Color.Black, .45f), 3f) { moveTo(55f, 50f); cubicTo(30f, 30f, 38f, 4f, 55f, 3f); cubicTo(74f, 4f, 78f, 30f, 55f, 50f) }
        val sheet = path { poly(30f, 24f, 80f, 24f, 108f, 56f, 108f, 198f, 2f, 198f, 2f, 56f) }
        fill(base, sheet without path { oval(55f, 50f, 7f) })
        line(dark, 4f) { oval(55f, 50f, 10f) }
        line(mark, 1.5f) { box(12f, 74f, 98f, 188f, 4f) }
    }
    ScrapKind.TICKET -> sketch(210f, 96f, color) {
        fill(base, path { box(0f, 0f, 210f, 96f, 8f) } without path { oval(0f, 48f, 13f); oval(210f, 48f, 13f); for (i in 0..7) box(152f, 6f + i * 11f, 155f, 12f + i * 11f, 1.5f) })
        line(mark, 2f) { box(22f, 14f, 140f, 82f, 4f) }
        fill(mark) { star(81f, 48f, 20f); box(170f, 28f, 190f, 34f, 3f); box(170f, 45f, 190f, 51f, 3f); box(170f, 62f, 190f, 68f, 3f) }
    }
    ScrapKind.LABEL -> sketch(190f, 120f, color) {
        fill(base) { box(0f, 0f, 190f, 120f, 16f) }
        fill(Color(0xFFFFFDF7)) { box(10f, 34f, 180f, 108f, 8f) }
        fill(lerp(base, Color.White, .75f)) { box(48f, 13f, 142f, 21f, 4f) }
        line(Color(0x401B1B1F), 1.5f) { for (y in listOf(60f, 84f)) { moveTo(24f, y); lineTo(166f, y) } }
    }
    ScrapKind.ENVELOPE -> sketch(200f, 136f, color) {
        fill(base) { box(0f, 0f, 200f, 136f, 6f) }
        fill(light) { poly(3f, 134f, 100f, 60f, 197f, 134f) }
        fill(dark) { moveTo(2f, 2f); lineTo(198f, 2f); lineTo(108f, 80f); quadraticTo(100f, 86f, 92f, 80f); close() }
        fill(Color(0xFFE5484D)) { heart(100f, 72f, 14f) }
    }
    ScrapKind.SPEECH_BUBBLE -> sketch(190f, 140f, color) {
        fill(base, path { box(0f, 0f, 190f, 108f, 38f) } with path { moveTo(38f, 92f); quadraticTo(40f, 122f, 22f, 139f); quadraticTo(62f, 134f, 78f, 100f); close() })
        fill(mark) { for (x in listOf(65f, 95f, 125f)) oval(x, 54f, 8f) }
    }
    ScrapKind.INSTANT_FRAME -> sketch(170f, 204f, color) {
        val window = path { box(13f, 14f, 157f, 158f, 2f) }
        fill(base, path { box(0f, 0f, 170f, 204f, 4f) } without window)
        line(mark, 1.2f) { addPath(window); box(.6f, .6f, 169.4f, 203.4f, 4f) }
    }
    ScrapKind.FILM_STRIP -> sketch(260f, 104f, color) {
        fill(base, path { box(0f, 0f, 260f, 104f, 3f) } without path {
            for (i in 0..2) box(7f + i * 84f, 20f, 85f + i * 84f, 84f, 5f)
            for (i in 0..12) for (y in listOf(5f, 89f)) box(6f + i * 20f, y, 16f + i * 20f, y + 10f, 2.5f)
        })
    }
    ScrapKind.POSTAGE -> sketch(150f, 180f, color) {
        val window = path { box(18f, 18f, 132f, 162f) }
        fill(base, perforated(150f, 180f, 5f) without window)
        line(mark, 1.5f) { addPath(window) }
    }
    ScrapKind.PHOTO_CORNER -> sketch(90f, 90f, color) {
        fill(base) { poly(0f, 0f, 90f, 0f, 0f, 90f) }
        fill(lerp(base, Color.White, .14f)) { poly(0f, 0f, 45f, 45f, 0f, 90f) }
        line(lerp(base, Color.White, .4f), 1.5f) { moveTo(6f, 6f); lineTo(74f, 6f); lineTo(6f, 74f); close() }
    }
    ScrapKind.DOILY -> sketch(190f, 190f, color) {
        val holes = path {
            for (i in 0 until 20) around(95f, 95f, 80f, i * 18.0).let { oval(it.x, it.y, 5f) }
            for (i in 0 until 20) around(95f, 95f, 66f, i * 18.0 + 9).let { oval(it.x, it.y, 3f) }
            for (i in 0 until 10) addPath(path { heart(95f, 47f, 8f) }.turned(i * 36f, 95f, 95f))
        }
        fill(base, scalloped(95f, 95f, 82f, 20, 12.5f) without holes)
        line(mark, 1.2f) { oval(95f, 95f, 36f) }
    }
    ScrapKind.LACE -> sketch(260f, 56f, color) {
        val band = path { box(0f, 4f, 260f, 32f) } with path { for (i in 0 until 10) oval(13f + i * 26f, 32f, 13f, 22f) }
        fill(base, band without path {
            for (i in 0 until 10) {
                oval(13f + i * 26f, 38f, 5.5f, 8f)
                oval(26f * i + 13f, 13f, 3f)
                oval(26f * i, 24f, 3.5f)
            }
        })
    }
    ScrapKind.PAPERCLIP -> sketch(54f, 150f, color) {
        val wire = path {
            moveTo(14f, 40f); lineTo(14f, 112f); cubicTo(14f, 136f, 42f, 136f, 42f, 112f); lineTo(42f, 26f)
            cubicTo(42f, -2f, 6f, -2f, 6f, 26f); lineTo(6f, 118f); cubicTo(6f, 156f, 49f, 156f, 49f, 118f); lineTo(49f, 44f)
        }
        line(dark, 6f) { addPath(wire) }
        line(light, 2f) { addPath(wire) }
    }
    ScrapKind.PUSHPIN -> sketch(80f, 110f, color) {
        fill(Color(0x33000000)) { oval(50f, 100f, 22f, 6f) }
        fill(Color(0xFF9AA3AE)) { poly(37.5f, 62f, 42.5f, 62f, 40f, 106f) }
        fill(dark) { oval(40f, 58f, 30f, 13f) }
        fill(base) { moveTo(26f, 20f); lineTo(54f, 20f); lineTo(58f, 56f); quadraticTo(40f, 66f, 22f, 56f); close() }
        fill(dark) { oval(40f, 22f, 25f, 12f) }
        fill(base) { oval(40f, 16f, 25f, 12f) }
        fill(light) { oval(33f, 13f, 9f, 4f) }
    }
    ScrapKind.STAPLE -> sketch(100f, 26f, color) {
        line(dark, 7f) { moveTo(6f, 20f); lineTo(6f, 8f); lineTo(94f, 8f); lineTo(94f, 20f) }
        line(light, 2f) { moveTo(8f, 7f); lineTo(92f, 7f) }
    }
    ScrapKind.SAFETY_PIN -> sketch(190f, 64f, color) {
        line(dark, 5f) { moveTo(150f, 20f); lineTo(30f, 12f); cubicTo(-2f, 10f, -2f, 54f, 26f, 52f); cubicTo(46f, 50f, 42f, 26f, 24f, 32f); moveTo(28f, 52f); lineTo(156f, 48f) }
        fill(base) { moveTo(146f, 8f); lineTo(168f, 8f); quadraticTo(188f, 12f, 188f, 32f); quadraticTo(188f, 54f, 168f, 56f); lineTo(146f, 56f); quadraticTo(160f, 32f, 146f, 8f); close() }
        fill(light) { oval(172f, 24f, 5f, 9f) }
    }
    ScrapKind.BUTTON -> sketch(100f, 100f, color) {
        val holes = path { for (x in listOf(40f, 60f)) for (y in listOf(40f, 60f)) oval(x, y, 5.5f) }
        fill(dark, path { oval(50f, 50f, 49f) } without holes)
        fill(base, path { oval(50f, 48f, 47f) } without holes)
        line(dark, 3f) { oval(50f, 49f, 34f) }
        line(Color(0xFFFFFDF7), 3.5f) { moveTo(40f, 40f); lineTo(60f, 60f); moveTo(60f, 40f); lineTo(40f, 60f) }
    }
    ScrapKind.WAX_SEAL -> sketch(120f, 120f, color) {
        val random = Random(11)
        fun blob(radius: Float, wobble: Float) = path {
            val at = List(14) { around(60f, 60f, radius - random.nextFloat() * wobble, it * 360.0 / 14) }
            fun between(i: Int) = (at[i % 14] + at[(i + 1) % 14]) / 2f
            moveTo(between(13).x, between(13).y)
            for (i in 0 until 14) quadraticTo(at[i].x, at[i].y, between(i).x, between(i).y)
            close()
        }
        fill(dark, blob(60f, 9f))
        fill(base, blob(54f, 7f))
        fill(dark) { oval(60f, 60f, 38f) }
        fill(lerp(base, Color.Black, .08f)) { oval(60f, 62f, 36f) }
        fill(light) { heart(60f, 62f, 19f) }
    }
    ScrapKind.POSTMARK -> sketch(200f, 110f, color) {
        val faded = base.copy(alpha = .75f)
        line(faded, 3.5f) { oval(55f, 55f, 51f); oval(55f, 55f, 33f) }
        fill(faded) { for (i in 0 until 16) around(55f, 55f, 42f, i * 22.5).let { oval(it.x, it.y, 2.4f) }; star(55f, 55f, 17f) }
        line(faded, 3.5f) {
            for (row in 0..4) {
                val y = 23f + row * 16f
                moveTo(112f, y)
                for (i in 0..2) { val x = 112f + i * 28f; quadraticTo(x + 7f, y - 9f, x + 14f, y); quadraticTo(x + 21f, y + 9f, x + 28f, y) }
            }
        }
    }
    ScrapKind.BOW -> sketch(180f, 136f, color) {
        val tail = path { moveTo(86f, 48f); quadraticTo(66f, 90f, 34f, 116f); lineTo(54f, 116f); lineTo(60f, 134f); quadraticTo(88f, 98f, 98f, 56f); close() }
        fill(dark, tail with tail.mirrored(90f))
        val loop = path { moveTo(90f, 46f); cubicTo(60f, 0f, 8f, -8f, 4f, 22f); cubicTo(0f, 44f, 0f, 60f, 8f, 78f); cubicTo(20f, 98f, 66f, 76f, 90f, 46f); close() }
        fill(base, loop with loop.mirrored(90f))
        val inner = path { moveTo(80f, 46f); cubicTo(58f, 24f, 26f, 18f, 24f, 36f); cubicTo(22f, 64f, 34f, 74f, 80f, 46f); close() }
        fill(dark, path { addPath(inner); addPath(inner.mirrored(90f)) })
        fill(light) { box(74f, 28f, 106f, 66f, 12f) }
        fill(base) { box(77f, 31f, 106f, 66f, 11f) }
    }
    ScrapKind.BUNTING -> sketch(280f, 100f, color) {
        fun cord(x: Float) = 6f + 120f * (x / 280f) * (1 - x / 280f)
        val tints = listOf(base, light, dark)
        for (i in 0 until 6) {
            val x = 12f + i * 43f
            fill(tints[i % 3]) { poly(x, cord(x), x + 40f, cord(x + 40f), x + 20f, cord(x + 20f) + 50f) }
        }
        line(lerp(base, Color.Black, .5f), 3f) { moveTo(2f, 6f); quadraticTo(140f, 66f, 278f, 6f) }
    }
    ScrapKind.SPARKLES -> sketch(120f, 120f, color) {
        fill(base) { sparkle(50f, 66f, 52f); sparkle(98f, 26f, 24f) }
        fill(light) { sparkle(50f, 66f, 26f); sparkle(98f, 96f, 16f) }
    }
    ScrapKind.HEARTS -> sketch(140f, 120f, color) {
        fill(light) { addPath(path { heart(108f, 36f, 24f) }.turned(18f, 108f, 36f)) }
        fill(base) { addPath(path { heart(56f, 62f, 45f) }.turned(-10f, 56f, 62f)) }
        fill(dark) { addPath(path { heart(108f, 94f, 17f) }.turned(8f, 108f, 94f)) }
        line(lerp(base, Color.White, .7f), 5f) { moveTo(26f, 58f); quadraticTo(23f, 42f, 36f, 37f) }
    }
    ScrapKind.DAISY -> sketch(130f, 130f, color) {
        for (i in 0 until 12) {
            val petal = path { oval(65f, 32f, 12.5f, 31f) }.turned(i * 30f, 65f, 65f)
            fill(if (i % 2 == 0) lerp(base, Color.Black, .1f) else base, petal)
        }
        fill(Color(0xFFE09F1F)) { oval(65f, 65f, 21f) }
        fill(Color(0xFFFFC93C)) { oval(63.5f, 63.5f, 18f) }
    }
    ScrapKind.SPRIG -> sketch(110f, 200f, color) {
        line(dark, 4f) { moveTo(50f, 198f); quadraticTo(64f, 110f, 55f, 34f) }
        for (i in 0..4) {
            val y = 168f - i * 30f
            val reach = 50f - i * 5f
            for (side in listOf(-1f, 1f)) fill(if (side < 0) base else lerp(base, Color.White, .2f)) {
                moveTo(56f, y)
                quadraticTo(56f + side * reach * .3f, y - 34f, 56f + side * reach, y - 30f)
                quadraticTo(56f + side * reach * .85f, y - 2f, 56f, y)
                close()
            }
        }
        fill(base) { moveTo(55f, 38f); quadraticTo(38f, 20f, 55f, 2f); quadraticTo(72f, 20f, 55f, 38f); close() }
    }
    ScrapKind.BUTTERFLY -> sketch(170f, 130f, color) {
        fun both(tint: Color, wing: Path) = fill(tint, path { addPath(wing); addPath(wing.mirrored(85f)) })
        both(dark, path { moveTo(85f, 66f); cubicTo(60f, 62f, 24f, 76f, 28f, 104f); cubicTo(34f, 136f, 76f, 128f, 85f, 78f); close() })
        both(base, path { moveTo(85f, 70f); cubicTo(74f, 26f, 32f, -4f, 8f, 8f); cubicTo(-6f, 20f, 10f, 80f, 85f, 74f); close() })
        both(light, path { oval(38f, 36f, 13f, 11f); oval(52f, 100f, 9f) })
        val body = lerp(base, Color.Black, .7f)
        line(body, 2.5f) { moveTo(85f, 46f); quadraticTo(82f, 22f, 68f, 14f); moveTo(85f, 46f); quadraticTo(88f, 22f, 102f, 14f) }
        fill(body) { oval(85f, 74f, 5f, 34f); oval(85f, 40f, 6.5f) }
    }
    ScrapKind.CLOUD -> sketch(190f, 116f, color) {
        fun cloud(drop: Float) = path { box(8f, 56f, 182f, 106f + drop, 25f) } with path { oval(62f, 54f, 36f) } with path { oval(114f, 46f, 44f) }
        fill(lerp(base, Color.Black, .12f), cloud(8f))
        fill(base, cloud(0f))
    }
    ScrapKind.RAINBOW -> sketch(200f, 116f, color) {
        val bands = listOf(lerp(base, Color(0xFFE5484D), .55f), base, lerp(base, Color.White, .4f), lerp(base, Color.White, .75f))
        bands.forEachIndexed { i, band ->
            val r = 92f - i * 15f
            line(band, 15.5f) { moveTo(100f - r, 112f); lineTo(100f - r, 100f); arcTo(Rect(100f - r, 100f - r, 100f + r, 100f + r), 180f, 180f, false); lineTo(100f + r, 112f) }
        }
    }
}

private fun sketch(width: Float, height: Float, color: Color, draw: Sketch.() -> Unit): ScrapArt {
    val sketch = Sketch(width, height, color).apply(draw)
    return ScrapArt(width, height, sketch.layers)
}

fun DrawScope.drawScrap(art: ScrapArt) {
    val fit = minOf(size.width / art.width, size.height / art.height)
    withTransform({
        translate(center.x, center.y)
        scale(fit, fit, Offset.Zero)
        translate(-art.width / 2, -art.height / 2)
    }) {
        for (layer in art.layers) drawPath(
            layer.path, layer.color, style = if (layer.stroke > 0) Stroke(layer.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round) else Fill,
        )
    }
}
