package np.com.manjultamrakar.collector.rendering

import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathIterator
import androidx.compose.ui.graphics.PathSegment
import kotlin.math.round

fun Path.outline(): String = buildString {
    val steps = iterator(PathIterator.ConicEvaluation.AsConic)
    val p = FloatArray(8)
    while (steps.hasNext()) {
        when (steps.next(p)) {
            PathSegment.Type.Move -> command('M', p[0], p[1])
            PathSegment.Type.Line -> command('L', p[2], p[3])
            PathSegment.Type.Quadratic -> command('Q', p[2], p[3], p[4], p[5])
            PathSegment.Type.Conic -> {
                val weight = p[6]
                val pull = 4 * weight / (3 * (1 + weight))
                command(
                    'C',
                    p[0] + (p[2] - p[0]) * pull, p[1] + (p[3] - p[1]) * pull,
                    p[4] + (p[2] - p[4]) * pull, p[5] + (p[3] - p[5]) * pull,
                    p[4], p[5],
                )
            }
            PathSegment.Type.Cubic -> command('C', p[2], p[3], p[4], p[5], p[6], p[7])
            PathSegment.Type.Close -> append('Z')
            PathSegment.Type.Done -> Unit
        }
    }
}

private fun StringBuilder.command(name: Char, vararg numbers: Float) {
    append(name)
    numbers.forEachIndexed { index, number ->
        if (index > 0) append(' ')
        append(round(number * 1000.0) / 1000.0)
    }
}
