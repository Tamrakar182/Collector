package com.tamrakar.collector.imaging

import com.tamrakar.collector.model.StickerFinish
import com.tamrakar.collector.model.StickerStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Draws a [StickerStyle] around a cutout. Pure and repeatable: same input, same pixels. */
object StickerStyler {

    /** The result is larger than [cut] by exactly the style's insets. */
    fun render(cut: PixelImage, style: StickerStyle): PixelImage {
        val side = max(cut.width, cut.height)
        val insets = style.insets
        val left = (insets.left * side).roundToInt()
        val top = (insets.top * side).roundToInt()
        val w = cut.width + left + (insets.right * side).roundToInt()
        val h = cut.height + top + (insets.bottom * side).roundToInt()

        val body = IntArray(w * h)
        val treated = treat(cut, style.finish, side)
        for (y in 0 until cut.height) treated.copyInto(body, (top + y) * w + left, y * cut.width, (y + 1) * cut.width)

        val glow = if (style.shadow > 0f) (StickerStyle.SHADOW_REACH * side).roundToInt() else 0
        val base = FloatArray(w * h)
        val under = IntArray(w * h)
        when (style.finish) {
            StickerFinish.OUTLINE, StickerFinish.PATTERN, StickerFinish.HOLO -> {
                val r = style.thickness * side
                val distance = distances(body, w, h)
                for (i in base.indices) {
                    base[i] = (r - distance[i] + 1f).coerceIn(0f, 1f)
                    if (base[i] > 0f) under[i] = when (style.finish) {
                        StickerFinish.PATTERN -> stripes(i % w, i / w, side, style.color.toInt())
                        StickerFinish.HOLO -> foil(i % w, i / w, side)
                        else -> style.color.toInt()
                    }
                }
            }
            StickerFinish.POLAROID, StickerFinish.STAMP -> card(base, under, w, h, glow, side, style)
            else -> for (i in base.indices) base[i] = (body[i] ushr 24) / 255f
        }

        val out = IntArray(w * h)
        val shade = if (style.shadow > 0f) shadow(base, w, h, side) else null
        val bare = style.finish !in Backed
        for (i in out.indices) {
            var c = 0
            if (shade != null) c = over(c, 0, shade[i] * style.shadow * .6f)
            if (!bare) c = over(c, under[i], base[i])
            out[i] = over(c, body[i], (body[i] ushr 24) / 255f)
        }
        return PixelImage(w, h, out)
    }

    private val Backed = setOf(StickerFinish.OUTLINE, StickerFinish.PATTERN, StickerFinish.HOLO, StickerFinish.POLAROID, StickerFinish.STAMP)

    /** [rgb] at [alpha] on top of straight-alpha [below]. */
    internal fun over(below: Int, rgb: Int, alpha: Float): Int {
        if (alpha <= 0f) return below
        val ba = (below ushr 24) / 255f
        val a = alpha + ba * (1 - alpha)
        fun mix(shift: Int): Int {
            val top = rgb shr shift and 255
            val bottom = below shr shift and 255
            return ((top * alpha + bottom * ba * (1 - alpha)) / a + .5f).toInt().coerceIn(0, 255)
        }
        return ((a * 255 + .5f).toInt() shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    private fun treat(cut: PixelImage, finish: StickerFinish, side: Int): IntArray {
        val w = cut.width
        val h = cut.height
        val src = cut.argb
        return when (finish) {
            StickerFinish.MONO -> IntArray(src.size) {
                // A little more contrast than plain grey, or photos look washed out.
                val l = luma(src[it])
                val v = ((l * l * (3 - 2 * l) * .5f + l * .5f) * 255).toInt().coerceIn(0, 255)
                (src[it] and (255 shl 24)) or (v shl 16) or (v shl 8) or v
            }
            StickerFinish.PIXEL -> {
                val cell = max(2, side / 30)
                val out = IntArray(src.size)
                for (by in 0 until h step cell) for (bx in 0 until w step cell) {
                    val x1 = min(w, bx + cell)
                    val y1 = min(h, by + cell)
                    val c = cut.crop(Box(bx, by, x1, y1)).shrunk(1).argb[0]
                    // Whole blocks or nothing, so the outline is blocky too.
                    if (c ushr 24 > 110) for (y in by until y1) out.fill(c or (255 shl 24), y * w + bx, y * w + x1)
                }
                out
            }
            StickerFinish.HALFTONE -> {
                val pitch = max(3f, side / 64f)
                val light = MaskOps.boxFilter(cut.luma(), w, h, max(1, (pitch / 3).toInt()))
                IntArray(src.size) { i ->
                    val x = (i % w).toFloat()
                    val y = (i / w).toFloat()
                    // A grid turned 45 degrees, as in print.
                    val u = (x + y) * .70711f / pitch
                    val v = (y - x) * .70711f / pitch
                    val du = u - floor(u) - .5f
                    val dv = v - floor(v) - .5f
                    val dot = .76f * sqrt((1f - light[i]).coerceIn(0f, 1f))
                    val ink = ((dot - sqrt(du * du + dv * dv)) * pitch + .5f).coerceIn(0f, 1f)
                    (src[i] and (255 shl 24)) or (over(0xFFFFFAF0.toInt(), 0x1B1A22, ink) and 0xFFFFFF)
                }
            }
            else -> src
        }
    }

    /** Exact distance in pixels to the nearest solid pixel (Felzenszwalb and Huttenlocher). */
    internal fun distances(image: IntArray, w: Int, h: Int): FloatArray {
        val far = 1e12f
        val d = FloatArray(w * h) { if (image[it] ushr 24 > 127) 0f else far }
        val n = max(w, h)
        val f = FloatArray(n)
        val v = IntArray(n)
        val z = FloatArray(n + 1)
        fun line(start: Int, stride: Int, length: Int) {
            for (q in 0 until length) f[q] = d[start + q * stride]
            var k = 0
            v[0] = 0
            z[0] = -far
            z[1] = far
            for (q in 1 until length) {
                var s: Float
                while (true) {
                    val p = v[k]
                    s = ((f[q] - f[p]) + (q.toFloat() * q - p.toFloat() * p)) / (2f * (q - p))
                    if (s > z[k] || k == 0) break
                    k--
                }
                if (s <= z[k]) { v[0] = q; z[1] = far; k = 0; continue }
                k++
                v[k] = q
                z[k] = s
                z[k + 1] = far
            }
            k = 0
            for (q in 0 until length) {
                while (z[k + 1] < q) k++
                val dx = (q - v[k]).toFloat()
                d[start + q * stride] = min(far, dx * dx + f[v[k]])
            }
        }
        for (x in 0 until w) line(x, w, h)
        for (y in 0 until h) line(y * w, 1, w)
        for (i in d.indices) d[i] = sqrt(d[i])
        return d
    }

    private fun shadow(shape: FloatArray, w: Int, h: Int, side: Int): FloatArray {
        val r = max(1, (side * .014f).roundToInt())
        val drop = (side * .02f).roundToInt()
        val moved = FloatArray(shape.size)
        for (y in drop until h) shape.copyInto(moved, y * w, (y - drop) * w, (y - drop + 1) * w)
        return MaskOps.boxFilter(MaskOps.boxFilter(moved, w, h, r), w, h, r)
    }

    private fun card(base: FloatArray, under: IntArray, w: Int, h: Int, glow: Int, side: Int, style: StickerStyle) {
        val stamp = style.finish == StickerFinish.STAMP
        val x1 = w - glow
        val y1 = h - glow
        val cw = x1 - glow
        val ch = y1 - glow
        val border = (side * if (stamp) .075f else .065f).roundToInt()
        val foot = if (stamp) border else (side * .225f).roundToInt()
        val nx = max(4, (cw / (side * .062f)).roundToInt())
        val ny = max(4, (ch / (side * .062f)).roundToInt())
        val hole = side * .019f
        val corner = side * .012f
        for (y in glow until y1) for (x in glow until x1) {
            val px = x - glow + .5f
            val py = y - glow + .5f
            val i = y * w + x
            base[i] = if (stamp) {
                // Holes sit on the edge itself, evenly spaced, one at each corner.
                val hx = (px / cw * nx).roundToInt() * cw.toFloat() / nx
                val hy = (py / ch * ny).roundToInt() * ch.toFloat() / ny
                val edgeX = min(px, cw - px)
                val edgeY = min(py, ch - py)
                val along = sqrt((px - hx) * (px - hx) + edgeY * edgeY)
                val beside = sqrt((py - hy) * (py - hy) + edgeX * edgeX)
                (min(along, beside) - hole + .5f).coerceIn(0f, 1f)
            } else {
                val dx = max(0f, corner - min(px, cw - px))
                val dy = max(0f, corner - min(py, ch - py))
                (corner - sqrt(dx * dx + dy * dy) + .5f).coerceIn(0f, 1f)
            }
            val window = px > border && px < cw - border && py > border && py < ch - foot
            under[i] = if (window) tint(style.color.toInt()) else 0xFFFFFDF8.toInt()
        }
    }

    /** White cards get a pale window, or a white sticker would vanish into its own frame. */
    private fun tint(c: Int) = if (c and 0xFFFFFF == 0xFFFFFF) 0xFFE9E4DA.toInt() else c

    private fun stripes(x: Int, y: Int, side: Int, color: Int): Int {
        val pitch = side * .045f
        val t = (x + y) / pitch
        val soft = (abs(t - floor(t) - .5f) - .25f) * pitch
        // White on white would be no pattern at all.
        val ink = if (color and 0xFFFFFF == 0xFFFFFF) 0xFFE5484D.toInt() else color
        return over(0xFFFFFFFF.toInt(), ink, (soft + .5f).coerceIn(0f, 1f))
    }

    private fun foil(x: Int, y: Int, side: Int): Int {
        val u = x / side.toFloat()
        val v = y / side.toFloat()
        val wave = u * 1.3f + v * .9f + .08f * sin(v * 14f) + .05f * sin(u * 23f)
        fun channel(shift: Float) = .72f + .28f * sin(((wave * 2f + shift) * 2 * PI).toFloat())
        val shine = .5f + .5f * sin((u - v) * 19f)
        val s = shine * shine * shine * .5f
        fun byte(c: Float) = ((c + (1 - c) * s) * 255).toInt().coerceIn(0, 255)
        return (255 shl 24) or (byte(channel(0f)) shl 16) or (byte(channel(.33f)) shl 8) or byte(channel(.66f))
    }
}
