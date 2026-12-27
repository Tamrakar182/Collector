package np.com.manjultamrakar.collector.canvas

import kotlin.math.abs
import kotlin.math.min
import np.com.manjultamrakar.collector.model.ElementTransform
import np.com.manjultamrakar.collector.model.LineContent

object Connectors {
    const val GAP = 8.0

    fun route(line: ElementTransform, content: LineContent, box: (String) -> ElementTransform?): ElementTransform =
        route(line, content.startId?.let(box), content.endId?.let(box), GAP * line.scale, content::heightFor)

    fun ends(line: ElementTransform): Pair<Vec, Vec> {
        val half = Vec(line.scaledWidth / 2, 0.0).rotated(line.rotation)
        val center = Vec(line.x, line.y)
        return center - half to center + half
    }

    fun route(line: ElementTransform, start: ElementTransform?, end: ElementTransform?, gap: Double, heightFor: (Double) -> Double): ElementTransform {
        val (freeStart, freeEnd) = ends(line)
        val from = start?.let { Vec(it.x, it.y) } ?: freeStart
        val to = end?.let { Vec(it.x, it.y) } ?: freeEnd
        val distance = (to - from).length
        if (distance == 0.0) return line
        val out = start?.let { exit(it, to) + gap } ?: 0.0
        val into = end?.let { exit(it, from) + gap } ?: 0.0
        val room = distance - out - into
        if (room <= gap) return line
        val along = (to - from) / distance
        val length = room / line.scale
        return Strokes.span(from + along * out, to - along * into, heightFor(length)).copy(width = length, scale = line.scale)
    }

    fun exit(box: ElementTransform, toward: Vec): Double {
        val local = (toward - Vec(box.x, box.y)).rotated(-box.rotation)
        val distance = local.length
        if (distance == 0.0) return 0.0
        val sideways = if (local.x == 0.0) Double.MAX_VALUE else box.scaledWidth / 2 / abs(local.x)
        val upright = if (local.y == 0.0) Double.MAX_VALUE else box.scaledHeight / 2 / abs(local.y)
        return min(sideways, upright) * distance
    }
}
