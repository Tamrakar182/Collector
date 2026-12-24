package com.tamrakar.collector.imaging

import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.Test

class MaskOpsTest {

    @Test fun resampleKeepsCornersAndInterpolates() {
        val src = floatArrayOf(0f, 1f, 1f, 0f)
        val out = MaskOps.resample(src, 2, 2, 3, 3)
        assertEquals(0f, out[0], 1e-6f)
        assertEquals(1f, out[2], 1e-6f)
        assertEquals(.5f, out[4], 1e-6f)
        assertEquals(0f, out[8], 1e-6f)
    }

    @Test fun boundsFindsSelectionOrNothing() {
        val w = 8
        val h = 6
        val mask = FloatArray(w * h)
        assertNull(MaskOps.bounds(mask, w, h))
        mask[2 * w + 3] = 1f
        mask[4 * w + 5] = .9f
        assertEquals(Box(3, 2, 6, 5), MaskOps.bounds(mask, w, h))
    }

    @Test fun iouAndBoxIou() {
        val a = floatArrayOf(1f, 1f, 0f, 0f)
        val b = floatArrayOf(1f, 0f, 1f, 0f)
        assertEquals(1f / 3, MaskOps.iou(a, b), 1e-6f)
        assertEquals(1f, MaskOps.iou(FloatArray(4), FloatArray(4)), 0f)
        assertEquals(1f / 7, MaskOps.boxIou(Box(0, 0, 2, 2), Box(1, 1, 3, 3)), 1e-6f)
        assertEquals(0f, MaskOps.boxIou(Box(0, 0, 1, 1), Box(2, 2, 3, 3)), 0f)
    }

    @Test fun boxFilterAveragesAndPreservesConstants() {
        val flat = FloatArray(20 * 10) { .7f }
        MaskOps.boxFilter(flat, 20, 10, 3).forEach { assertEquals(.7f, it, 1e-5f) }
        val impulse = FloatArray(9).also { it[4] = 9f }
        assertEquals(1f, MaskOps.boxFilter(impulse, 3, 3, 1)[4], 1e-5f)
    }

    @Test fun downsampleThenUpsampleRoundTripsSmoothData() {
        val w = 40
        val h = 24
        val ramp = FloatArray(w * h) { (it % w) / (w - 1f) }
        val low = MaskOps.downsample(ramp, w, h, 4)
        val back = MaskOps.upsample(low, 10, 6, 4, w, h)
        for (y in 0 until h) for (x in 4 until w - 4) assertEquals(ramp[y * w + x], back[y * w + x], .02f)
    }

    /**
     * A soft, slightly misplaced mask (what upscaling the 512 px model output gives) next to a
     * sharp photo edge should come out sharper and pulled onto that edge.
     */
    @Test fun guidedFilterSnapsMaskToImageEdge() {
        val w = 64
        val h = 32
        val edge = 37
        val guide = FloatArray(w * h) { if (it % w < edge) .9f else .1f }
        val soft = FloatArray(w * h) { i -> ((edge + 2 - i % w) / 10f + .5f).coerceIn(0f, 1f) }
        val out = MaskOps.tighten(MaskOps.guidedFilter(guide, soft, w, h, radius = 8, eps = 1e-3f, subsample = 2))
        val row = 16 * w
        fun width(m: FloatArray) = (0 until w).count { m[row + it] in .1f..<.9f }
        assertTrue(width(out) * 3 <= width(soft) * 2, "edge should get sharper: ${width(soft)} -> ${width(out)}")
        assertTrue(out[row + edge - 2] > .9f, "inside the edge stays opaque")
        assertTrue(soft[row + edge + 1] > .5f && out[row + edge + 2] < .25f, "past the edge gets cut off")
        assertTrue(out[row + 2] > .99f, "far inside opaque")
        assertTrue(out[row + w - 2] < .01f, "far outside clear")
    }

    @Test fun guidedFilterLeavesUniformMasksAlone() {
        val w = 30
        val h = 20
        val guide = FloatArray(w * h) { ((it * 7919) % 100) / 100f }
        val full = MaskOps.guidedFilter(guide, FloatArray(w * h) { 1f }, w, h, 4, 1e-3f, 2)
        full.forEach { assertEquals(1f, it, 1e-3f) }
        val empty = MaskOps.guidedFilter(guide, FloatArray(w * h), w, h, 4, 1e-3f, 2)
        empty.forEach { assertEquals(0f, it, 1e-3f) }
    }

    @Test fun tightenSnapsExtremes() {
        val a = MaskOps.tighten(floatArrayOf(0f, .03f, .5f, .97f, 1f))
        assertEquals(0f, a[1], 0f)
        assertEquals(.5f, a[2], 1e-6f)
        assertEquals(1f, a[3], 0f)
    }
}
