package np.com.manjultamrakar.collector.canvas

import kotlin.math.floor

class GridScale(
    val step: Double,
    val startX: Double,
    val startY: Double,
    val firstColumnIsMajor: Boolean,
    val firstRowIsMajor: Boolean,
    val minorAlpha: Float,
) {
    companion object {
        fun of(camera: Camera, base: Double, minStep: Double): GridScale {
            var world = base
            while (world * camera.zoom < minStep) world *= 2
            while (world * camera.zoom >= minStep * 2) world /= 2
            val step = world * camera.zoom
            val left = camera.visible.left
            val top = camera.visible.top
            val column = floor(left / world)
            val row = floor(top / world)
            return GridScale(
                step,
                startX = (column * world - left) * camera.zoom,
                startY = (row * world - top) * camera.zoom,
                firstColumnIsMajor = column % 2 == 0.0,
                firstRowIsMajor = row % 2 == 0.0,
                minorAlpha = ((step / minStep) - 1).coerceIn(0.0, 1.0).toFloat(),
            )
        }
    }
}
