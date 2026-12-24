package com.tamrakar.collector.canvas

import com.tamrakar.collector.model.CanvasElement
import com.tamrakar.collector.model.ElementTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A point or offset. The parameter or property name says which space it is in. */
data class Vec(val x: Double, val y: Double) {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y)
    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y)
    operator fun times(k: Double) = Vec(x * k, y * k)
    operator fun div(k: Double) = Vec(x / k, y / k)
    val length get() = hypot(x, y)

    fun rotated(degrees: Double): Vec {
        val r = degrees * PI / 180
        val c = cos(r)
        val s = sin(r)
        return Vec(x * c - y * s, x * s + y * c)
    }

    companion object {
        val Zero = Vec(0.0, 0.0)
    }
}

data class Rect(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val height get() = bottom - top
    val center get() = Vec(left + width / 2, top + height / 2)

    fun overlaps(o: Rect) = left <= o.right && right >= o.left && top <= o.bottom && bottom >= o.top
    fun contains(o: Rect) = left <= o.left && right >= o.right && top <= o.top && bottom >= o.bottom
    operator fun contains(p: Vec) = p.x in left..right && p.y in top..bottom
    fun union(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))
    fun inflate(by: Double) = Rect(left - by, top - by, right + by, bottom + by)
}

/** Corners in world space, clockwise from the element's own top left. */
fun ElementTransform.corners(): List<Vec> {
    val c = Vec(x, y)
    val w = scaledWidth / 2
    val h = scaledHeight / 2
    return listOf(Vec(-w, -h), Vec(w, -h), Vec(w, h), Vec(-w, h)).map { it.rotated(rotation) + c }
}

fun ElementTransform.bounds(): Rect {
    val r = rotation * PI / 180
    val c = abs(cos(r))
    val s = abs(sin(r))
    val w = (scaledWidth * c + scaledHeight * s) / 2
    val h = (scaledWidth * s + scaledHeight * c) / 2
    return Rect(x - w, y - h, x + w, y + h)
}

/** World point to the element's unscaled local space, whose origin is the element's centre. */
fun ElementTransform.toLocal(world: Vec): Vec = (world - Vec(x, y)).rotated(-rotation) / scale

fun ElementTransform.contains(world: Vec, slop: Double = 0.0): Boolean {
    val p = (world - Vec(x, y)).rotated(-rotation)
    return abs(p.x) <= scaledWidth / 2 + slop && abs(p.y) <= scaledHeight / 2 + slop
}

fun Iterable<CanvasElement>.unionBounds(): Rect? {
    var out: Rect? = null
    for (e in this) e.transform.bounds().let { b -> out = out?.union(b) ?: b }
    return out
}

fun normalizeDegrees(degrees: Double): Double {
    val d = degrees % 360
    return if (d > 180) d - 360 else if (d <= -180) d + 360 else d
}

/**
 * Move, uniform scale and rotation about [pivot]. The offset is kept relative to the pivot, so
 * precision does not suffer a billion units from the origin.
 */
data class Similarity(
    val pivot: Vec,
    val offset: Vec = Vec.Zero,
    val scale: Double = 1.0,
    val rotation: Double = 0.0,
) {
    fun apply(p: Vec): Vec = ((p - pivot) * scale).rotated(rotation) + offset + pivot

    fun apply(t: ElementTransform): ElementTransform {
        val c = apply(Vec(t.x, t.y))
        return t.copy(x = c.x, y = c.y, scale = t.scale * scale, rotation = normalizeDegrees(t.rotation + rotation))
    }

    /** Follows this by scaling and rotating about [about], then moving by [move]. */
    fun then(about: Vec, move: Vec, by: Double, degrees: Double): Similarity {
        val center = pivot + offset
        val next = ((center - about) * by).rotated(degrees) + about + move
        return copy(offset = next - pivot, scale = scale * by, rotation = rotation + degrees)
    }

    val isIdentity get() = offset == Vec.Zero && scale == 1.0 && rotation == 0.0
}

fun angleDegrees(v: Vec) = atan2(v.y, v.x) * 180 / PI
