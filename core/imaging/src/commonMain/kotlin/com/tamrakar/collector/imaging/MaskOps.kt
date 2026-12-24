package com.tamrakar.collector.imaging

import kotlin.math.max
import kotlin.math.min

/** Axis-aligned box in pixels; [right] and [bottom] are exclusive. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val area get() = width.toLong() * height
}

/**
 * Pure helpers on row-major, single-channel masks, adapted from CutOut. No platform code, so it is
 * unit tested on the JVM.
 */
object MaskOps {

    /** Corner-aligned bilinear resample, matching how MediaPipe upscales its masks. */
    fun resample(src: FloatArray, sw: Int, sh: Int, dw: Int, dh: Int): FloatArray {
        require(src.size == sw * sh)
        val out = FloatArray(dw * dh)
        val sx = if (dw > 1) (sw - 1f) / (dw - 1) else 0f
        val sy = if (dh > 1) (sh - 1f) / (dh - 1) else 0f
        for (y in 0 until dh) {
            val fy = y * sy
            val y0 = min(fy.toInt(), sh - 1)
            val y1 = min(y0 + 1, sh - 1)
            val ty = fy - y0
            val r0 = y0 * sw
            val r1 = y1 * sw
            val o = y * dw
            for (x in 0 until dw) {
                val fx = x * sx
                val x0 = min(fx.toInt(), sw - 1)
                val x1 = min(x0 + 1, sw - 1)
                val tx = fx - x0
                val a = src[r0 + x0] + (src[r0 + x1] - src[r0 + x0]) * tx
                val b = src[r1 + x0] + (src[r1 + x1] - src[r1 + x0]) * tx
                out[o + x] = a + (b - a) * ty
            }
        }
        return out
    }

    /** Bounding box of values above [threshold], or null when there are none. */
    fun bounds(mask: FloatArray, w: Int, h: Int, threshold: Float = .5f): Box? {
        var left = w
        var top = h
        var right = -1
        var bottom = -1
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                if (mask[row + x] > threshold) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    bottom = y
                }
            }
        }
        return if (right < 0) null else Box(left, top, right + 1, bottom + 1)
    }

    /** How much of the picture's border is selected. Backgrounds run off the edges; subjects mostly do not. */
    fun edgeShare(mask: FloatArray, w: Int, h: Int, threshold: Float = .5f): Float {
        var on = 0
        for (x in 0 until w) { if (mask[x] > threshold) on++; if (mask[(h - 1) * w + x] > threshold) on++ }
        for (y in 0 until h) { if (mask[y * w] > threshold) on++; if (mask[y * w + w - 1] > threshold) on++ }
        return on / (2f * (w + h))
    }

    fun count(mask: FloatArray, threshold: Float = .5f): Int = mask.count { it > threshold }

    /** Intersection over union of two thresholded masks; 1 when both are empty. */
    fun iou(a: FloatArray, b: FloatArray, threshold: Float = .5f): Float {
        require(a.size == b.size)
        var inter = 0
        var union = 0
        for (i in a.indices) {
            val x = a[i] > threshold
            val y = b[i] > threshold
            if (x && y) inter++
            if (x || y) union++
        }
        return if (union == 0) 1f else inter.toFloat() / union
    }

    fun boxIou(a: Box, b: Box): Float {
        val iw = min(a.right, b.right) - max(a.left, b.left)
        val ih = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (iw <= 0 || ih <= 0) return 0f
        val inter = iw.toLong() * ih
        return inter.toFloat() / (a.area + b.area - inter)
    }

    /** Mean over a (2r+1)² window, shrinking the window at the borders. */
    fun boxFilter(src: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val tmp = FloatArray(w * h)
        val line = FloatArray(max(w, h) + 1)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) line[x + 1] = line[x] + src[row + x]
            for (x in 0 until w) {
                val lo = max(x - r, 0)
                val hi = min(x + r + 1, w)
                tmp[row + x] = (line[hi] - line[lo]) / (hi - lo)
            }
        }
        val out = FloatArray(w * h)
        for (x in 0 until w) {
            for (y in 0 until h) line[y + 1] = line[y] + tmp[y * w + x]
            for (y in 0 until h) {
                val lo = max(y - r, 0)
                val hi = min(y + r + 1, h)
                out[y * w + x] = (line[hi] - line[lo]) / (hi - lo)
            }
        }
        return out
    }

    /** Averages s×s blocks; the result is ceil(w/s) × ceil(h/s). */
    fun downsample(src: FloatArray, w: Int, h: Int, s: Int): FloatArray {
        if (s == 1) return src.copyOf()
        val lw = (w + s - 1) / s
        val lh = (h + s - 1) / s
        val sum = FloatArray(lw * lh)
        val n = IntArray(lw * lh)
        for (y in 0 until h) {
            val ly = (y / s) * lw
            val row = y * w
            for (x in 0 until w) {
                val i = ly + x / s
                sum[i] += src[row + x]
                n[i]++
            }
        }
        for (i in sum.indices) sum[i] /= n[i]
        return sum
    }

    /** Inverse of [downsample]: bilinear between block centers. */
    fun upsample(src: FloatArray, lw: Int, lh: Int, s: Int, w: Int, h: Int): FloatArray {
        if (s == 1) return src.copyOf()
        val out = FloatArray(w * h)
        val half = (s - 1) / 2f
        for (y in 0 until h) {
            val fy = ((y - half) / s).coerceIn(0f, lh - 1f)
            val y0 = fy.toInt()
            val y1 = min(y0 + 1, lh - 1)
            val ty = fy - y0
            for (x in 0 until w) {
                val fx = ((x - half) / s).coerceIn(0f, lw - 1f)
                val x0 = fx.toInt()
                val x1 = min(x0 + 1, lw - 1)
                val tx = fx - x0
                val a = src[y0 * lw + x0] + (src[y0 * lw + x1] - src[y0 * lw + x0]) * tx
                val b = src[y1 * lw + x0] + (src[y1 * lw + x1] - src[y1 * lw + x0]) * tx
                out[y * w + x] = a + (b - a) * ty
            }
        }
        return out
    }

    /**
     * Fast guided filter (He & Sun, 2015). Pulls the edges of [input] onto the edges of [guide],
     * which turns a soft, low-resolution mask into one that follows the photo's real outlines.
     * The linear coefficients are solved at 1/[subsample] resolution and applied at full size.
     */
    fun guidedFilter(
        guide: FloatArray,
        input: FloatArray,
        w: Int,
        h: Int,
        radius: Int,
        eps: Float,
        subsample: Int = 1,
    ): FloatArray {
        val s = max(1, subsample)
        val lw = (w + s - 1) / s
        val lh = (h + s - 1) / s
        val r = max(1, radius / s)
        val i = downsample(guide, w, h, s)
        val p = downsample(input, w, h, s)
        val n = lw * lh
        val ii = FloatArray(n) { i[it] * i[it] }
        val ip = FloatArray(n) { i[it] * p[it] }
        val meanI = boxFilter(i, lw, lh, r)
        val meanP = boxFilter(p, lw, lh, r)
        val corrI = boxFilter(ii, lw, lh, r)
        val corrIp = boxFilter(ip, lw, lh, r)
        val a = FloatArray(n)
        val b = FloatArray(n)
        for (k in 0 until n) {
            val varI = corrI[k] - meanI[k] * meanI[k]
            val cov = corrIp[k] - meanI[k] * meanP[k]
            a[k] = cov / (varI + eps)
            b[k] = meanP[k] - a[k] * meanI[k]
        }
        val meanA = upsample(boxFilter(a, lw, lh, r), lw, lh, s, w, h)
        val meanB = upsample(boxFilter(b, lw, lh, r), lw, lh, s, w, h)
        for (k in meanA.indices) meanA[k] = (meanA[k] * guide[k] + meanB[k]).coerceIn(0f, 1f)
        return meanA
    }

    /** Snaps near-opaque and near-clear values while keeping a smooth ramp in between. */
    fun tighten(alpha: FloatArray, low: Float = .06f, high: Float = .94f): FloatArray {
        val span = high - low
        for (k in alpha.indices) {
            val t = ((alpha[k] - low) / span).coerceIn(0f, 1f)
            alpha[k] = t * t * (3 - 2 * t)
        }
        return alpha
    }
}
