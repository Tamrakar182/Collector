package com.tamrakar.collector.canvas

import kotlin.math.abs
import kotlin.math.round

/** A line to show while something is aligned. [at] is on the axis it fixes; from/to on the other. */
data class Guide(val vertical: Boolean, val at: Double, val from: Double, val to: Double)

data class Snap(val move: Vec, val guides: List<Guide>)

object Snapping {
    /** Nudge that lines [moving]'s edges or centre up with the nearest of [others]. World units. */
    fun align(moving: Rect, others: List<Rect>, tolerance: Double): Snap {
        var dx = Double.NaN
        var dy = Double.NaN
        var xWith: Rect? = null
        var yWith: Rect? = null
        var xAt = 0.0
        var yAt = 0.0
        for (o in others) {
            for (target in o.xs()) for (own in moving.xs()) {
                val d = target - own
                if (abs(d) <= tolerance && (dx.isNaN() || abs(d) < abs(dx))) { dx = d; xWith = o; xAt = target }
            }
            for (target in o.ys()) for (own in moving.ys()) {
                val d = target - own
                if (abs(d) <= tolerance && (dy.isNaN() || abs(d) < abs(dy))) { dy = d; yWith = o; yAt = target }
            }
        }
        val move = Vec(if (dx.isNaN()) 0.0 else dx, if (dy.isNaN()) 0.0 else dy)
        val moved = Rect(moving.left + move.x, moving.top + move.y, moving.right + move.x, moving.bottom + move.y)
        return Snap(
            move,
            listOfNotNull(
                xWith?.let { Guide(true, xAt, minOf(it.top, moved.top), maxOf(it.bottom, moved.bottom)) },
                yWith?.let { Guide(false, yAt, minOf(it.left, moved.left), maxOf(it.right, moved.right)) },
            ),
        )
    }

    /** Correction in degrees that brings [angle] to a multiple of [step], or null if not close. */
    fun rotation(angle: Double, step: Double = 45.0, tolerance: Double = 3.5): Double? {
        val d = round(angle / step) * step - angle
        return if (abs(d) <= tolerance) d else null
    }

    private fun Rect.xs() = doubleArrayOf(left, center.x, right)
    private fun Rect.ys() = doubleArrayOf(top, center.y, bottom)
}
