package com.tamrakar.collector.segmentation

import android.content.Context
import android.graphics.Bitmap
import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.span
import com.tamrakar.collector.imaging.Box
import com.tamrakar.collector.imaging.Mask
import com.tamrakar.collector.imaging.MaskOps
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.imaging.Prompt
import com.tamrakar.collector.imaging.SegmenterCapabilities
import com.tamrakar.collector.imaging.SubjectMask
import com.tamrakar.collector.imaging.SubjectSegmenter
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Magic Touch v2 for "this thing here", EfficientDet to find things unasked. Adapted from CutOut. */
class MagicTouchSegmenter(context: Context, private val analytics: Analytics) : SubjectSegmenter {
    private val context = context.applicationContext
    override val capabilities = SegmenterCapabilities(anyPoint = true, negativePrompts = true)

    // The models are not thread safe. The thread goes away when it has been idle for a while.
    private val thread = ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "segmenter")
    }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()

    // Two instances: one keeps the whole photo encoded, the other takes close-ups, so a close-up
    // never throws away the encoding every other tap relies on.
    private var whole: MagicTouch? = null
    private var close: MagicTouch? = null
    private var detector: SubjectDetector? = null
    private var detectorFailed = false
    private var source: PixelImage? = null
    private var bitmap: Bitmap? = null

    private fun whole() = whole ?: analytics.span("segmentation.model_loaded") { MagicTouch(context) }.also { whole = it }
    private fun close() = close ?: MagicTouch(context).also { close = it }

    private fun bitmap(image: PixelImage): Bitmap {
        bitmap?.let { if (source === image) return it }
        // Models see opaque pictures; transparent areas become white, not black.
        val solid = IntArray(image.argb.size) {
            val c = image.argb[it]
            if (c ushr 24 == 255) c else {
                val a = c ushr 24
                fun mix(shift: Int) = ((c shr shift and 255) * a + 255 * (255 - a)) / 255 shl shift
                (255 shl 24) or mix(16) or mix(8) or mix(0)
            }
        }
        return Bitmap.createBitmap(solid, image.width, image.height, Bitmap.Config.ARGB_8888).also { bitmap = it; source = image }
    }

    override suspend fun select(image: PixelImage, prompts: List<Prompt>): SubjectMask? = withContext(thread) {
        val b = bitmap(image)
        val mask = pick(b, prompts)
        if (MaskOps.bounds(mask, b.width, b.height) == null) null else SubjectMask(Mask.of(b.width, b.height, mask), confidence(mask))
    }

    override suspend fun subjects(image: PixelImage): List<SubjectMask> = withContext(thread) {
        val b = bitmap(image)
        val w = b.width
        val h = b.height
        val found = detect(b).filter { it.box.width() * it.box.height() > .02f * w * h }.sortedByDescending { prominence(it, w, h) }
        if (found.isEmpty()) {
            val middle = pick(b, listOf(Prompt(w / 2f, h / 2f)))
            val box = MaskOps.bounds(middle, w, h)
            // Better to ask for a tap than to offer a wall or the floor.
            return@withContext if (box == null || box.area > .9f * w * h || MaskOps.edgeShare(middle, w, h) > .2f || MaskOps.count(middle) < .01f * w * h) emptyList()
            else listOf(SubjectMask(Mask.of(w, h, middle), confidence(middle)))
        }
        val lead = prominence(found[0], w, h)
        val kept = ArrayList<FloatArray>()
        found.take(3).filterIndexed { i, s -> i == 0 || (s.score >= .5f && prominence(s, w, h) > .35f * lead) }.mapNotNull { s ->
            coroutineContext.ensureActive()
            val mask = pick(b, listOf(bestPoint(b, s)))
            // Two detections of one thing would otherwise become two stickers of it.
            if (MaskOps.count(mask) == 0 || kept.any { MaskOps.iou(it, mask) > .6f }) null else {
                kept += mask
                SubjectMask(Mask.of(w, h, mask), s.score)
            }
        }
    }

    override suspend fun release() = withContext(thread) {
        whole?.close(); close?.close(); detector?.close()
        whole = null; close = null; detector = null
        source = null; bitmap = null
    }

    /**
     * A first pass over the whole frame finds the object. When it is small, a second pass on a crop
     * around it recovers detail lost at the model's 768 px input.
     */
    private suspend fun pick(image: Bitmap, prompts: List<Prompt>): FloatArray {
        val w = image.width
        val h = image.height
        val coarse = whole().run { use(image); segment(prompts) }
        coroutineContext.ensureActive()
        val box = MaskOps.bounds(coarse, w, h) ?: return coarse
        if (box.area > .25f * w * h) return coarse
        val pad = (max(box.width, box.height) * .2f).toInt() + 8
        val area = Box(max(0, box.left - pad), max(0, box.top - pad), min(w, box.right + pad), min(h, box.bottom + pad))
        if (area.width < 24 || area.height < 24) return coarse
        val inside = prompts.filter { it.x.toInt() in area.left until area.right && it.y.toInt() in area.top until area.bottom }
        if (inside.none { it.keep }) return coarse
        val fine = close().run {
            use(Bitmap.createBitmap(image, area.left, area.top, area.width, area.height))
            segment(inside.map { it.copy(x = it.x - area.left, y = it.y - area.top) })
        }
        // If the two disagree badly, cropping changed what the point lands on: trust the overview.
        val before = FloatArray(area.width * area.height)
        for (y in 0 until area.height) System.arraycopy(coarse, (area.top + y) * w + area.left, before, y * area.width, area.width)
        if (MaskOps.iou(before, fine) < .5f) return coarse
        val out = FloatArray(w * h)
        for (y in 0 until area.height) System.arraycopy(fine, y * area.width, out, (area.top + y) * w + area.left, area.width)
        return out
    }

    /** The middle of a box is often background, such as between legs. Keeps the point whose mask fills it best. */
    private fun bestPoint(image: Bitmap, subject: Subject): Prompt {
        val b = subject.box
        val target = Box(b.left.toInt(), b.top.toInt(), b.right.toInt() + 1, b.bottom.toInt() + 1)
        val candidates = listOf(.5f, .3f, .7f).map { Prompt(b.centerX(), b.top + b.height() * it) }
        var best = candidates[0]
        var bestScore = -1f
        for (p in candidates) {
            val mask = whole().run { use(image); segment(listOf(p)) }
            val score = MaskOps.boxIou(MaskOps.bounds(mask, image.width, image.height) ?: continue, target)
            if (score > bestScore + .02f) { best = p; bestScore = score }
            if (score > .85f) break
        }
        return best
    }

    /** Larger, surer and more central detections win. */
    private fun prominence(s: Subject, w: Int, h: Int): Float {
        val area = s.box.width() * s.box.height() / (w.toFloat() * h)
        val dx = s.box.centerX() / w - .5f
        val dy = s.box.centerY() / h - .5f
        return s.score * sqrt(area) * (.6f + .4f * (1f - min(1f, sqrt(dx * dx + dy * dy) * 1.2f)))
    }

    private fun confidence(mask: FloatArray): Float {
        var sum = 0f
        var n = 0
        for (v in mask) if (v > .5f) { sum += v; n++ }
        return if (n == 0) 0f else sum / n
    }

    private fun detect(image: Bitmap): List<Subject> {
        if (detectorFailed) return emptyList()
        return try {
            (detector ?: SubjectDetector(context).also { detector = it }).detect(image)
        } catch (e: Exception) {
            failed(e)
        } catch (e: LinkageError) {
            failed(e)
        }
    }

    /** Tapping still works without it. */
    private fun failed(e: Throwable): List<Subject> {
        detectorFailed = true
        analytics.error("segmentation.detector_unavailable", e)
        return emptyList()
    }
}
