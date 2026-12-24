package com.tamrakar.collector.imaging

import kotlin.math.max
import kotlin.math.min

/** Upright image as straight (not premultiplied) ARGB, row by row. */
class PixelImage(val width: Int, val height: Int, val argb: IntArray) {
    init { require(argb.size == width * height && width > 0 && height > 0) }

    fun crop(box: Box): PixelImage {
        val out = IntArray(box.width * box.height)
        for (y in 0 until box.height) argb.copyInto(out, y * box.width, (box.top + y) * width + box.left, (box.top + y) * width + box.right)
        return PixelImage(box.width, box.height, out)
    }

    /** Box-averaged so that the longer side is at most [maxSide]. Transparent pixels do not tint their neighbours. */
    fun shrunk(maxSide: Int): PixelImage {
        val longest = max(width, height)
        if (longest <= maxSide) return this
        val w = max(1, (width.toLong() * maxSide / longest).toInt())
        val h = max(1, (height.toLong() * maxSide / longest).toInt())
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val y0 = (y.toLong() * height / h).toInt()
            val y1 = max(y0 + 1, ((y + 1L) * height / h).toInt())
            for (x in 0 until w) {
                val x0 = (x.toLong() * width / w).toInt()
                val x1 = max(x0 + 1, ((x + 1L) * width / w).toInt())
                var a = 0L; var r = 0L; var g = 0L; var b = 0L
                for (sy in y0 until y1) for (sx in x0 until x1) {
                    val c = argb[sy * width + sx]
                    val ca = c ushr 24
                    a += ca
                    r += ca * (c shr 16 and 255)
                    g += ca * (c shr 8 and 255)
                    b += ca * (c and 255)
                }
                if (a > 0) out[y * w + x] = ((a / ((y1 - y0) * (x1 - x0))).toInt() shl 24) or ((r / a).toInt() shl 16) or ((g / a).toInt() shl 8) or (b / a).toInt()
            }
        }
        return PixelImage(w, h, out)
    }

    /** Brightness from 0 to 1. */
    fun luma() = FloatArray(argb.size) { luma(argb[it]) }
}

internal fun luma(c: Int) = ((c shr 16 and 255) * .299f + (c shr 8 and 255) * .587f + (c and 255) * .114f) / 255f

/** How much of each pixel is wanted, 0 to 255. */
class Mask(val width: Int, val height: Int, val alpha: ByteArray) {
    init { require(alpha.size == width * height) }

    fun floats() = FloatArray(alpha.size) { (alpha[it].toInt() and 255) / 255f }
    fun share() = alpha.count { it.toInt() and 255 > 127 } / alpha.size.toFloat()

    fun resized(w: Int, h: Int) = if (w == width && h == height) this else of(w, h, MaskOps.resample(floats(), width, height, w, h))

    /** White with the mask as transparency: how masks are stored. */
    fun toImage() = PixelImage(width, height, IntArray(alpha.size) { (alpha[it].toInt() and 255 shl 24) or 0xFFFFFF })

    companion object {
        fun of(w: Int, h: Int, values: FloatArray) = Mask(w, h, ByteArray(values.size) { (values[it].coerceIn(0f, 1f) * 255f + .5f).toInt().toByte() })
        fun of(image: PixelImage) = Mask(image.width, image.height, ByteArray(image.argb.size) { (image.argb[it] ushr 24).toByte() })
    }
}

/** A cutout and where in the photo it came from. */
class Cut(val image: PixelImage, val box: Box)

object Cutter {
    /**
     * Applies [mask] to [photo] and trims to what is left; null when nothing is. Pixels that were
     * cut away are written as zero, so the result cannot give away the background.
     */
    fun cut(photo: PixelImage, mask: Mask, refine: Boolean): Cut? {
        val w = photo.width
        val h = photo.height
        require(mask.width == w && mask.height == h)
        var alpha = mask.floats()
        if (refine) {
            // The filter holds about 14 working copies, so they are kept to 640 px on the longer side:
            // phones may give an app no more than 100 to 200 MB.
            val side = max(w, h)
            alpha = MaskOps.tighten(
                MaskOps.guidedFilter(photo.luma(), alpha, w, h, radius = max(3, side / 128), eps = 1.5e-3f, subsample = (side + 639) / 640),
            )
        }
        val solid = MaskOps.bounds(alpha, w, h) ?: return null
        // Room for the soft edge just outside the half-way line.
        val box = Box(max(0, solid.left - 2), max(0, solid.top - 2), min(w, solid.right + 2), min(h, solid.bottom + 2))
        val out = IntArray(box.width * box.height)
        for (y in 0 until box.height) for (x in 0 until box.width) {
            val i = (box.top + y) * w + box.left + x
            val c = photo.argb[i]
            val a = (alpha[i] * (c ushr 24) + .5f).toInt()
            if (a > 0) out[y * box.width + x] = (a shl 24) or (c and 0xFFFFFF)
        }
        clean(out, box.width, box.height)
        return Cut(PixelImage(box.width, box.height, out), box)
    }

    /**
     * Half-transparent edge pixels are a mix of subject and background, which shows as a dark or
     * pale fringe on new paper. They take their colour from the solid pixels next to them instead.
     */
    private fun clean(argb: IntArray, w: Int, h: Int) {
        val r = max(4, max(w, h) / 100)
        val solid = FloatArray(argb.size) { if (argb[it] ushr 24 >= SOLID) 1f else 0f }
        val weight = MaskOps.boxFilter(solid, w, h, r)
        fun channel(shift: Int) = MaskOps.boxFilter(FloatArray(argb.size) { solid[it] * (argb[it] shr shift and 255) }, w, h, r)
        val red = channel(16)
        val green = channel(8)
        val blue = channel(0)
        for (i in argb.indices) {
            val a = argb[i] ushr 24
            if (a == 0 || a >= SOLID || weight[i] < .002f) continue
            fun value(c: FloatArray) = (c[i] / weight[i] + .5f).toInt().coerceIn(0, 255)
            argb[i] = (a shl 24) or (value(red) shl 16) or (value(green) shl 8) or value(blue)
        }
    }

    private const val SOLID = 246
}
