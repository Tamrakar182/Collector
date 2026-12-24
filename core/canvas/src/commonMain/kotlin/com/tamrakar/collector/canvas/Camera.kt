package com.tamrakar.collector.canvas

import kotlin.math.min

/**
 * World to viewport mapping. [x]/[y] is the world point at the viewport centre and [zoom] is
 * pixels per world unit. All arithmetic is Double and relative to the camera; only the result,
 * which is a screen-sized number, is ever narrowed to Float.
 */
data class Camera(
    val x: Double = 0.0,
    val y: Double = 0.0,
    val zoom: Double = 1.0,
    val viewportWidth: Double = 0.0,
    val viewportHeight: Double = 0.0,
) {
    val hasViewport get() = viewportWidth > 0 && viewportHeight > 0

    fun toScreen(world: Vec) = Vec(screenX(world.x), screenY(world.y))
    fun screenX(worldX: Double) = (worldX - x) * zoom + viewportWidth / 2
    fun screenY(worldY: Double) = (worldY - y) * zoom + viewportHeight / 2

    fun toWorld(screen: Vec) = Vec(
        x + (screen.x - viewportWidth / 2) / zoom,
        y + (screen.y - viewportHeight / 2) / zoom,
    )

    val visible: Rect
        get() {
            val w = viewportWidth / 2 / zoom
            val h = viewportHeight / 2 / zoom
            return Rect(x - w, y - h, x + w, y + h)
        }

    /** Content follows a drag of [delta] pixels. */
    fun pannedBy(delta: Vec) = copy(x = x - delta.x / zoom, y = y - delta.y / zoom)

    /** The world point under [focus] stays there, even when the zoom limit is reached. */
    fun zoomedBy(factor: Double, focus: Vec): Camera {
        val next = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val anchor = toWorld(focus)
        return copy(
            x = anchor.x - (focus.x - viewportWidth / 2) / next,
            y = anchor.y - (focus.y - viewportHeight / 2) / next,
            zoom = next,
        )
    }

    fun fitting(bounds: Rect, padding: Insets, maxZoom: Double): Camera {
        if (!hasViewport) return this
        val w = (viewportWidth - padding.left - padding.right).coerceAtLeast(1.0)
        val h = (viewportHeight - padding.top - padding.bottom).coerceAtLeast(1.0)
        val z = min(w / bounds.width.coerceAtLeast(1e-6), h / bounds.height.coerceAtLeast(1e-6))
            .coerceIn(MIN_ZOOM, maxZoom)
        val c = bounds.center
        return copy(
            x = c.x + (padding.right - padding.left) / 2 / z,
            y = c.y + (padding.bottom - padding.top) / 2 / z,
            zoom = z,
        )
    }

    data class Insets(val left: Double, val top: Double, val right: Double, val bottom: Double)

    companion object {
        const val MIN_ZOOM = 0.01
        const val MAX_ZOOM = 64.0
    }
}
