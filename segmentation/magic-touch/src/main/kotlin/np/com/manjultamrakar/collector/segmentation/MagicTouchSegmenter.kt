package np.com.manjultamrakar.collector.segmentation

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.span
import np.com.manjultamrakar.collector.imaging.Box
import np.com.manjultamrakar.collector.imaging.Mask
import np.com.manjultamrakar.collector.imaging.MaskOps
import np.com.manjultamrakar.collector.imaging.PixelImage
import np.com.manjultamrakar.collector.imaging.Prompt
import np.com.manjultamrakar.collector.imaging.SegmenterCapabilities
import np.com.manjultamrakar.collector.imaging.SubjectMask
import np.com.manjultamrakar.collector.imaging.SubjectSegmenter
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class MagicTouchSegmenter(context: Context, private val analytics: Analytics) : SubjectSegmenter {
    private val context = context.applicationContext
    override val capabilities = SegmenterCapabilities(anyPoint = true, negativePrompts = true)

    private val thread = ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        Thread(it, "segmenter")
    }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()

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
            return@withContext if (box == null || box.area > .9f * w * h || MaskOps.edgeShare(middle, w, h) > .2f || MaskOps.count(middle) < .01f * w * h) emptyList()
            else listOf(SubjectMask(Mask.of(w, h, middle), confidence(middle)))
        }
        val lead = prominence(found[0], w, h)
        val kept = ArrayList<FloatArray>()
        found.take(3).filterIndexed { i, s -> i == 0 || (s.score >= .5f && prominence(s, w, h) > .35f * lead) }.mapNotNull { s ->
            coroutineContext.ensureActive()
            val mask = pick(b, listOf(bestPoint(b, s)))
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
        val before = FloatArray(area.width * area.height)
        for (y in 0 until area.height) System.arraycopy(coarse, (area.top + y) * w + area.left, before, y * area.width, area.width)
        if (MaskOps.iou(before, fine) < .5f) return coarse
        val out = FloatArray(w * h)
        for (y in 0 until area.height) System.arraycopy(fine, y * area.width, out, (area.top + y) * w + area.left, area.width)
        return out
    }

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

    private fun failed(e: Throwable): List<Subject> {
        detectorFailed = true
        analytics.error("segmentation.detector_unavailable", e)
        return emptyList()
    }
}
