package np.com.manjultamrakar.collector.canvas

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import np.com.manjultamrakar.collector.model.ElementTransform

class PlacedStroke(val transform: ElementTransform, val points: List<Float>)

object Strokes {
    fun place(path: List<Vec>, width: Double, tolerance: Double): PlacedStroke? {
        if (path.isEmpty()) return null
        val kept = simplify(path, tolerance)
        val left = kept.minOf { it.x }
        val right = kept.maxOf { it.x }
        val top = kept.minOf { it.y }
        val bottom = kept.maxOf { it.y }
        val center = Vec((left + right) / 2, (top + bottom) / 2)
        val points = ArrayList<Float>(kept.size * 2)
        for (p in kept) {
            points += rounded(p.x - center.x, width)
            points += rounded(p.y - center.y, width)
        }
        return PlacedStroke(ElementTransform(center.x, center.y, right - left + width, bottom - top + width), points)
    }

    fun simplify(path: List<Vec>, tolerance: Double): List<Vec> {
        if (path.size < 3) return path
        val keep = BooleanArray(path.size)
        keep[0] = true
        keep[path.lastIndex] = true
        val spans = ArrayDeque<Pair<Int, Int>>()
        spans += 0 to path.lastIndex
        while (spans.isNotEmpty()) {
            val (from, to) = spans.removeLast()
            var farthest = -1
            var distance = tolerance
            for (i in from + 1 until to) {
                val d = distanceToSegment(path[i], path[from], path[to])
                if (d > distance) { distance = d; farthest = i }
            }
            if (farthest < 0) continue
            keep[farthest] = true
            spans += from to farthest
            spans += farthest to to
        }
        return path.filterIndexed { i, _ -> keep[i] }
    }

    fun touches(points: List<Float>, at: Vec, reach: Double): Boolean {
        val count = points.size / 2
        fun point(i: Int) = Vec(points[i * 2].toDouble(), points[i * 2 + 1].toDouble())
        if (count == 1) return (point(0) - at).length <= reach
        for (i in 1 until count) if (distanceToSegment(at, point(i - 1), point(i)) <= reach) return true
        return false
    }

    fun distanceToSegment(p: Vec, a: Vec, b: Vec): Double {
        val along = b - a
        val square = along.x * along.x + along.y * along.y
        if (square == 0.0) return (p - a).length
        val t = max(0.0, min(1.0, ((p.x - a.x) * along.x + (p.y - a.y) * along.y) / square))
        return (p - (a + along * t)).length
    }

    fun arc(length: Double, bend: Double): List<Float> = List((ARC_STEPS + 1) * 2) { i ->
        val t = (i / 2).toDouble() / ARC_STEPS
        (if (i % 2 == 0) (t - .5) * length else -4 * bend * length * t * (1 - t)).toFloat()
    }

    fun span(from: Vec, to: Vec, height: Double): ElementTransform {
        val along = to - from
        val center = (from + to) / 2.0
        return ElementTransform(center.x, center.y, along.length, height, rotation = angleDegrees(along))
    }

    private const val ARC_STEPS = 24

    private fun rounded(value: Double, width: Double): Float {
        var step = 1.0
        while (width * step < 40 && step < 1_000_000) step *= 10
        val scaled = value * step
        return if (abs(scaled) < Int.MAX_VALUE) (scaled.roundToInt() / step).toFloat() else value.toFloat()
    }
}
