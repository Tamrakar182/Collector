package com.tamrakar.collector.imaging

import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class PixelPoint(val x: Float, val y: Float)

/**
 * A mask being worked on. Every pixel remembers which pick it came from, so that one photo can be
 * turned into several separate stickers.
 */
class MaskEditor(val width: Int, val height: Int) {
    private var alpha = ByteArray(width * height)
    private var labels = ByteArray(width * height)
    private var lastLabel = 0
    private class Step(val alpha: Runs, val labels: Runs, val lastLabel: Int)
    private val undo = ArrayDeque<Step>()

    val canUndo get() = undo.isNotEmpty()
    val isEmpty get() = alpha.none { it.toInt() and 255 > 127 }

    fun mask() = Mask(width, height, alpha.copyOf())

    fun isSelected(x: Int, y: Int) = x in 0 until width && y in 0 until height && alpha[y * width + x].toInt() and 255 > 127

    private fun remember() {
        undo.addLast(Step(Runs.of(alpha), Runs.of(labels), lastLabel))
        if (undo.size > MAX_UNDO) undo.removeFirst()
    }

    fun undo() {
        val s = undo.removeLastOrNull() ?: return
        s.alpha.into(alpha)
        s.labels.into(labels)
        lastLabel = s.lastLabel
    }

    /** Starts from [mask] without anything to undo. */
    fun load(mask: Mask) {
        require(mask.width == width && mask.height == height)
        undo.clear()
        alpha = mask.alpha.copyOf()
        lastLabel = 1
        labels = ByteArray(alpha.size) { if (alpha[it] != 0.toByte()) 1 else 0 }
    }

    /** Adds things as one step, each a piece of its own. */
    fun add(masks: List<Mask>) {
        remember()
        for (m in masks) {
            if (lastLabel == MAX_LABELS) lastLabel--
            val label = (++lastLabel).toByte()
            for (i in alpha.indices) {
                val v = m.alpha[i].toInt() and 255
                if (v > alpha[i].toInt() and 255) {
                    alpha[i] = v.toByte()
                    labels[i] = label
                }
            }
        }
    }

    fun remove(mask: Mask) {
        remember()
        for (i in alpha.indices) alpha[i] = min(alpha[i].toInt() and 255, 255 - (mask.alpha[i].toInt() and 255)).toByte()
    }

    fun clear() {
        remember()
        alpha.fill(0)
    }

    /**
     * A soft round brush along [points]. Overlapping stamps do not build up. What is painted joins
     * the piece the stroke starts on, or the latest one.
     */
    fun paint(points: List<PixelPoint>, radius: Float, keep: Boolean) {
        if (points.isEmpty()) return
        remember()
        val r = max(1f, radius)
        val hard = r * .55f
        val step = max(1f, r * .25f)
        val first = points[0]
        val start = first.y.toInt().coerceIn(0, height - 1) * width + first.x.toInt().coerceIn(0, width - 1)
        if (lastLabel == 0) lastLabel = 1
        val label = if (alpha[start].toInt() and 255 > 127) labels[start] else lastLabel.toByte()

        fun stamp(cx: Float, cy: Float) {
            for (y in max(0, (cy - r).toInt())..min(height - 1, (cy + r).toInt() + 1)) {
                val dy = y - cy
                for (x in max(0, (cx - r).toInt())..min(width - 1, (cx + r).toInt() + 1)) {
                    val dx = x - cx
                    val d = sqrt(dx * dx + dy * dy)
                    if (d >= r) continue
                    val t = if (d <= hard) 1f else 1f - (d - hard) / (r - hard)
                    val v = (t * t * (3 - 2 * t) * 255f + .5f).toInt()
                    val i = y * width + x
                    val now = alpha[i].toInt() and 255
                    if (!keep) alpha[i] = min(now, 255 - v).toByte() else if (v > now) {
                        alpha[i] = v.toByte()
                        labels[i] = label
                    }
                }
            }
        }
        stamp(first.x, first.y)
        for (k in 1 until points.size) {
            val a = points[k - 1]
            val b = points[k]
            val n = ceil(hypot(b.x - a.x, b.y - a.y) / step).toInt()
            for (i in 1..n) stamp(a.x + (b.x - a.x) * i / n, a.y + (b.y - a.y) * i / n)
        }
    }

    /** One mask per pick that still has something worth keeping. */
    fun pieces(): List<Mask> {
        val sizes = IntArray(MAX_LABELS + 1)
        for (i in alpha.indices) if (alpha[i].toInt() and 255 > 127) sizes[labels[i].toInt()]++
        val least = max(16, (alpha.size * .0005f).toInt())
        return sizes.indices.filter { it > 0 && sizes[it] >= least }.map { l ->
            Mask(width, height, ByteArray(alpha.size) { if (labels[it].toInt() == l) alpha[it] else 0 })
        }
    }

    private companion object {
        const val MAX_UNDO = 16
        const val MAX_LABELS = 100
    }
}

/** Run-length encoded bytes. Masks are mostly flat, so a snapshot shrinks from megabytes to kilobytes. */
internal class Runs private constructor(private val ends: IntArray, private val values: ByteArray) {
    fun into(out: ByteArray) {
        var from = 0
        for (i in ends.indices) {
            out.fill(values[i], from, ends[i])
            from = ends[i]
        }
    }

    companion object {
        fun of(bytes: ByteArray): Runs {
            var count = 0
            for (i in bytes.indices) if (i == bytes.lastIndex || bytes[i] != bytes[i + 1]) count++
            val ends = IntArray(count)
            val values = ByteArray(count)
            var n = 0
            for (i in bytes.indices) if (i == bytes.lastIndex || bytes[i] != bytes[i + 1]) {
                ends[n] = i + 1
                values[n++] = bytes[i]
            }
            return Runs(ends, values)
        }
    }
}
