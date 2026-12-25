package com.tamrakar.collector.imaging

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Size in pixels of an exported picture, and where the piece goes on it. */
data class ExportFrame(val width: Int, val height: Int) {
    val isValid get() = width in MIN_SIDE..MAX_SIDE && height in MIN_SIDE..MAX_SIDE

    /**
     * The largest centred box with the piece's proportions, leaving [margin] of the shorter side free
     * all round. Whole pixels, so that a piece filling the frame leaves no faint edge.
     */
    fun place(pieceWidth: Int, pieceHeight: Int, margin: Float): Box {
        val gap = min(width, height) * margin.coerceIn(0f, .45f)
        val k = min((width - 2 * gap) / pieceWidth, (height - 2 * gap) / pieceHeight)
        val w = (pieceWidth * k).roundToInt().coerceIn(1, width)
        val h = (pieceHeight * k).roundToInt().coerceIn(1, height)
        val left = (width - w) / 2
        val top = (height - h) / 2
        return Box(left, top, left + w, top + h)
    }

    companion object {
        const val MIN_SIDE = 16

        /** Enough for a 12 MP photo untouched. */
        const val MAX_SIDE = 4096

        /** The smallest frame of proportions [ratio] (width over height) that holds the piece at full size, within the limit. */
        fun around(pieceWidth: Int, pieceHeight: Int, ratio: Double): ExportFrame {
            val w = max(pieceWidth.toDouble(), pieceHeight * ratio)
            val h = w / ratio
            val k = min(1.0, MAX_SIDE / max(w, h))
            return ExportFrame((w * k).roundToInt().coerceAtLeast(1), (h * k).roundToInt().coerceAtLeast(1))
        }
    }
}
