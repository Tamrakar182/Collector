package com.tamrakar.collector.imaging

import com.tamrakar.collector.model.StickerFinish
import com.tamrakar.collector.model.StickerStyle
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StickerTest {
    private fun square(w: Int, h: Int, l: Int, t: Int, r: Int, b: Int) =
        Mask(w, h, ByteArray(w * h) { if (it % w in l until r && it / w in t until b) -1 else 0 })

    @Test fun cutHoldsNothingOfTheBackground() {
        val secret = 0xFF123456.toInt()
        val photo = PixelImage(100, 80, IntArray(8000) { if (it % 100 in 30 until 60 && it / 100 in 20 until 50) 0xFFCC2200.toInt() else secret })
        val cut = assertNotNull(Cutter.cut(photo, square(100, 80, 30, 20, 60, 50), refine = false))
        assertEquals(Box(28, 18, 62, 52), cut.box)
        assertTrue(cut.image.argb.none { it and 0xFFFFFF == secret and 0xFFFFFF })
        assertEquals(900, cut.image.argb.count { it == 0xFFCC2200.toInt() })
        assertNull(Cutter.cut(photo, Mask(100, 80, ByteArray(8000)), refine = false))
    }

    @Test fun softEdgesTakeTheSubjectsColour() {
        // A white square on black whose mask fades over a few pixels, as real ones do.
        val photo = PixelImage(100, 100, IntArray(10000) { if (it % 100 in 30 until 70 && it / 100 in 30 until 70) -1 else 0xFF000000.toInt() })
        val mask = Mask(100, 100, ByteArray(10000) { i ->
            val edge = min(min(i % 100 - 26, 73 - i % 100), min(i / 100 - 26, 73 - i / 100))
            (edge.coerceIn(0, 6) * 255 / 6).toByte()
        })
        val cut = assertNotNull(Cutter.cut(photo, mask, refine = false)).image
        assertTrue(cut.argb.filter { it ushr 24 in 100..240 }.all { it and 255 > 200 })
    }

    @Test fun distancesMatchBruteForce() {
        val random = Random(4)
        repeat(20) {
            val w = random.nextInt(3, 24)
            val h = random.nextInt(3, 24)
            val image = IntArray(w * h) { if (random.nextInt(12) == 0) -1 else 0 }
            image[random.nextInt(image.size)] = -1
            val fast = StickerStyler.distances(image, w, h)
            for (i in image.indices) {
                val slow = image.indices.filter { image[it] == -1 }.minOf { hypot((it % w - i % w).toFloat(), (it / w - i / w).toFloat()) }
                assertTrue(abs(slow - fast[i]) < .01f, "$w x $h at $i: $slow vs ${fast[i]}")
            }
        }
    }

    @Test fun everyFinishKeepsTheSizeItPromised() {
        val cut = PixelImage(120, 90, IntArray(120 * 90) { i -> if (hypot(i % 120 - 60f, i / 120 - 45f) < 40) 0xFF3366CC.toInt() else 0 })
        for (finish in StickerFinish.entries) for (shadow in listOf(0f, .5f)) {
            val style = StickerStyle(finish, 0xFFFF8800, .5f, shadow)
            val out = StickerStyler.render(cut, style)
            val side = max(cut.width, cut.height)
            assertTrue(abs(out.width - cut.width - (style.insets.left + style.insets.right) * side) <= 1.01f, "$style")
            assertTrue(abs(out.height - cut.height - (style.insets.top + style.insets.bottom) * side) <= 1.01f, "$style")
            val middle = out.argb[((style.insets.top * side).toInt() + 45) * out.width + (style.insets.left * side).toInt() + 60]
            assertEquals(255, middle ushr 24, "$style")
            // A clipped shadow or outline would show as a hard edge along the border of the picture.
            if (finish != StickerFinish.POLAROID && finish != StickerFinish.STAMP) {
                val edge = (0 until out.width).maxOf { max(out.argb[it] ushr 24, out.argb[(out.height - 1) * out.width + it] ushr 24) }
                assertTrue(edge < 12, "$style reaches the edge with $edge")
            }
        }
    }

    @Test fun outlineSurroundsTheCutInTheChosenColour() {
        val cut = PixelImage(100, 100, IntArray(10000) { if (it % 100 in 20 until 80 && it / 100 in 20 until 80) 0xFF000000.toInt() else 0 })
        val style = StickerStyle(StickerFinish.OUTLINE, 0xFFFF0000, 1f)
        val out = StickerStyler.render(cut, style)
        val pad = (out.width - 100) / 2
        assertEquals(0xFFFF0000.toInt(), out.argb[(pad + 50) * out.width + pad + 17])
        assertEquals(0, out.argb[(pad + 50) * out.width + pad + 8] ushr 24)
    }

    @Test fun picksBecomePieces() {
        val e = MaskEditor(100, 100)
        assertTrue(e.isEmpty)
        e.add(listOf(square(100, 100, 5, 5, 35, 35), square(100, 100, 60, 60, 90, 90)))
        assertEquals(2, e.pieces().size)
        // Joins the piece it starts on, even though the other was picked later.
        e.paint(listOf(PixelPoint(20f, 20f), PixelPoint(20f, 50f)), 6f, keep = true)
        assertEquals(2, e.pieces().size)
        assertTrue(e.pieces()[0].alpha[45 * 100 + 20].toInt() and 255 > 200)
        e.remove(square(100, 100, 60, 60, 90, 90))
        assertEquals(1, e.pieces().size)
        assertFalse(e.isSelected(75, 75))
        e.undo(); e.undo(); e.undo()
        assertTrue(e.isEmpty)
        assertFalse(e.canUndo)
    }

    @Test fun eraserWinsAndStrokesDoNotBuildUp() {
        val e = MaskEditor(60, 60)
        val stroke = listOf(PixelPoint(10f, 30f), PixelPoint(50f, 30f))
        e.paint(stroke, 8f, keep = true)
        val once = e.mask().alpha
        e.paint(stroke, 8f, keep = true)
        assertTrue(once.contentEquals(e.mask().alpha))
        e.paint(stroke, 12f, keep = false)
        assertTrue(e.isEmpty)
    }

    @Test fun shrinkingIgnoresTheColourOfTransparentPixels() {
        val out = PixelImage(4, 2, intArrayOf(-0x10000, 0x0000FF00, -0x10000, 0x0000FF00, -0x10000, 0x0000FF00, -0x10000, 0x0000FF00)).shrunk(2)
        assertEquals(2, out.width)
        assertEquals(0xFF0000, out.argb[0] and 0xFFFFFF)
        assertEquals(127, out.argb[0] ushr 24)
    }

    @Test fun runsGiveBackExactlyWhatWentIn() {
        val random = Random(9)
        for (data in listOf(ByteArray(0), ByteArray(1) { 7 }, ByteArray(500), ByteArray(500) { it.toByte() }, ByteArray(5000) { (random.nextInt(20) / 19).toByte() })) {
            val out = ByteArray(data.size) { 99 }
            Runs.of(data).into(out)
            assertTrue(data.contentEquals(out))
        }
    }

    @Test fun backgroundsRunOffTheEdges() {
        assertEquals(1f, MaskOps.edgeShare(FloatArray(200) { 1f }, 20, 10))
        assertEquals(0f, MaskOps.edgeShare(square(20, 10, 4, 2, 9, 8).floats(), 20, 10))
        // Standing on the bottom edge, as people in photos do.
        assertTrue(MaskOps.edgeShare(square(20, 20, 7, 4, 13, 20).floats(), 20, 20) < .2f)
    }

    @Test fun maskSurvivesStorage() {
        val m = Mask(16, 16, ByteArray(256) { it.toByte() })
        assertTrue(m.alpha.contentEquals(Mask.of(m.toImage()).alpha))
        assertEquals(8, min(m.resized(8, 8).width, 8))
    }
}
