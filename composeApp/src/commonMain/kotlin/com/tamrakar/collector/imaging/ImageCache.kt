package com.tamrakar.collector.imaging

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.app.PlatformServices
import com.tamrakar.collector.storage.AssetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.TimeSource

/**
 * Decoded images in a few fixed sizes, bounded by bytes. Main thread only; decoding happens
 * elsewhere. Drawing never waits: it takes the best size already here and asks for the right one.
 */
class ImageCache(
    private val assets: AssetStore,
    private val services: PlatformServices,
    private val analytics: Analytics,
    private val scope: CoroutineScope,
    private val pictures: StickerPictures,
) {
    private class Slot(val bitmap: ImageBitmap, val bytes: Long, var lastUsed: Long)
    private class Images {
        val slots = arrayOfNulls<Slot>(LEVELS.size)
        val pending = BooleanArray(LEVELS.size)
        val failed = BooleanArray(LEVELS.size)
        var wantedAt = 0L
        var wantedLevel = 0

        /** Transparency of the smallest size, for telling what a finger is on. */
        var outline: Mask? = null
    }

    private val images = HashMap<String, Images>()
    private val decoders = Dispatchers.IO.limitedParallelism(3)
    private var frame = 0L

    /** Read this while drawing to be redrawn when a better image arrives. */
    var version by mutableIntStateOf(0)
        private set
    var bytes = 0L
        private set
    var pendingCount = 0
        private set
    var hits = 0L
        private set
    var misses = 0L
        private set
    val budget get() = services.imageCacheBytes

    fun beginFrame() { frame++ }

    /** Best available image for something [pixels] long on screen, or null if none is ready. */
    fun get(assetId: String, pixels: Float): ImageBitmap? {
        val want = levelFor(pixels)
        val entry = images.getOrPut(assetId) { Images() }
        entry.wantedAt = frame
        entry.wantedLevel = want
        val exact = entry.slots[want]
        if (exact != null) {
            exact.lastUsed = frame
            hits++
            return exact.bitmap
        }
        misses++
        if (!entry.failed[want]) {
            // Something tiny first when there is nothing at all, so photos never pop in from blank.
            if (want > 1 && entry.slots.all { it == null }) request(assetId, entry, 0)
            request(assetId, entry, want)
        }
        for (d in 1 until LEVELS.size) {
            val slot = entry.slots.getOrNull(want - d) ?: entry.slots.getOrNull(want + d) ?: continue
            slot.lastUsed = frame
            return slot.bitmap
        }
        return null
    }

    /**
     * Whether the picture is solid within [reach] of a point, all as fractions of its size. Null
     * when not known yet, in which case it is being loaded for next time.
     */
    fun isSolid(assetId: String, x: Double, y: Double, reachX: Double, reachY: Double): Boolean? {
        val entry = images.getOrPut(assetId) { Images() }
        val mask = entry.outline ?: entry.slots[0]?.bitmap?.let { b ->
            val pixels = IntArray(b.width * b.height)
            b.readPixels(pixels)
            Mask.of(PixelImage(b.width, b.height, pixels)).also { entry.outline = it }
        }
        if (mask == null) {
            entry.wantedAt = frame
            request(assetId, entry, 0)
            return null
        }
        val x0 = ((x - reachX) * mask.width).toInt().coerceAtLeast(0)
        val x1 = ((x + reachX) * mask.width).toInt().coerceAtMost(mask.width - 1)
        val y0 = ((y - reachY) * mask.height).toInt().coerceAtLeast(0)
        val y1 = ((y + reachY) * mask.height).toInt().coerceAtMost(mask.height - 1)
        // Shadows are fainter than this, and are not something to grab.
        for (py in y0..y1) for (px in x0..x1) if (mask.alpha[py * mask.width + px].toInt() and 255 > SOLID) return true
        return false
    }

    private fun request(id: String, entry: Images, level: Int) {
        if (entry.pending[level] || entry.failed[level]) return
        entry.pending[level] = true
        pendingCount++
        scope.launch {
            var skipped = false
            var ms = 0.0
            val bitmap = withContext(decoders) {
                // By the time a decoder is free this may have scrolled away or changed size.
                if (frame - entry.wantedAt > STALE_FRAMES || (level != 0 && entry.wantedLevel != level)) {
                    skipped = true
                    null
                } else {
                    // Decoding only: time spent queueing says nothing about the image.
                    val started = TimeSource.Monotonic.markNow()
                    load(id, level).also { ms = started.elapsedNow().inWholeMicroseconds / 1000.0 }
                }
            }
            entry.pending[level] = false
            pendingCount--
            if (bitmap != null) {
                store(entry, level, bitmap)
                version++
                if (ms > SLOW_MS) analytics.track("image.slow_decode", Level.DEBUG, durationMs = ms) { "size" to LEVELS[level] }
            } else if (skipped) {
                version++
            } else {
                entry.failed[level] = true
                analytics.track("image.unreadable", Level.WARN) { "size" to LEVELS[level] }
            }
        }
    }

    private suspend fun load(id: String, level: Int): ImageBitmap? {
        val size = LEVELS[level]
        if (StickerPictures.isDerived(id)) return pictures.file(id)?.let { services.codec.decode(it, size) }
        val thumb = assets.thumbnail(id, size)
        if (level <= LAST_THUMBNAIL && services.files.exists(thumb)) services.codec.decode(thumb, size)?.let { return it }
        return services.codec.decode(assets.original(id), size)
    }

    private fun store(entry: Images, level: Int, bitmap: ImageBitmap) {
        val size = bitmap.width.toLong() * bitmap.height * 4
        entry.slots[level]?.let { bytes -= it.bytes }
        entry.slots[level] = Slot(bitmap, size, frame)
        bytes += size
        if (bytes > budget) evict()
    }

    private fun evict() {
        class Candidate(val owner: Images, val level: Int, val slot: Slot)
        val candidates = ArrayList<Candidate>()
        for (e in images.values) for (l in e.slots.indices) e.slots[l]?.let { candidates += Candidate(e, l, it) }
        candidates.sortWith(compareBy({ it.slot.lastUsed }, { -it.level }))
        val target = budget * 8 / 10
        var evicted = 0
        for (c in candidates) {
            if (bytes <= target || c.slot.lastUsed >= frame - 1) break
            c.owner.slots[c.level] = null
            bytes -= c.slot.bytes
            evicted++
        }
        images.entries.removeAll { (_, e) -> e.slots.all { it == null } && e.pending.none { it } && e.failed.none { it } }
        analytics.track("image.evicted", Level.DEBUG) { "count" to evicted; "bytes" to bytes }
    }

    /** Called when the system is short of memory. */
    fun trim() {
        for (e in images.values) for (l in e.slots.indices) if (l > 0) e.slots[l]?.let { bytes -= it.bytes; e.slots[l] = null }
        analytics.track("image.trimmed", Level.WARN) { "bytes" to bytes }
        version++
    }

    companion object {
        /** Longest side in pixels. The first two are kept on disk as thumbnails. */
        val LEVELS = intArrayOf(128, 384, 1024, 2560)
        const val LAST_THUMBNAIL = 1
        private const val STALE_FRAMES = 12
        private const val SOLID = 160
        private const val SLOW_MS = 120.0

        fun levelFor(pixels: Float): Int {
            for (i in LEVELS.indices) if (pixels <= LEVELS[i] * 1.15f) return i
            return LEVELS.lastIndex
        }
    }
}
