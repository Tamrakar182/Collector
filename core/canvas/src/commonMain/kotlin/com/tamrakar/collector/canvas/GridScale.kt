package com.tamrakar.collector.canvas

import kotlin.math.floor

/**
 * Background pattern spacing. As the camera zooms out each step merges into one twice as wide; the
 * lines that are about to go fade first, so the pattern never pops.
 */
class GridScale(
    /** On-screen distance between lines. */
    val step: Double,
    val startX: Double,
    val startY: Double,
    /** Whether the first column and row belong to the coarser grid that is staying. */
    val firstColumnIsMajor: Boolean,
    val firstRowIsMajor: Boolean,
    /** Opacity of the lines that are not on the coarser grid. */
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
