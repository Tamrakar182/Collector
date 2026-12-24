package com.tamrakar.collector.imaging

import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.app.PlatformServices
import com.tamrakar.collector.model.StickerStyle
import com.tamrakar.collector.storage.AssetStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.Path
import kotlin.time.TimeSource

/** Finds or makes the file behind a `StickerContent.pictureId`. Never on the main thread. */
class StickerPictures(private val assets: AssetStore, private val services: PlatformServices, private val analytics: Analytics) {
    // One at a time: the same picture is often asked for in two sizes at once, and each is large.
    private val making = Mutex()

    /** Null when the cutout itself cannot be read. */
    suspend fun file(pictureId: String): Path? {
        val cut = pictureId.substringBefore(SEPARATOR)
        val key = pictureId.substringAfter(SEPARATOR, "")
        if (key.isEmpty()) return assets.original(cut)
        val path = assets.derivative(cut, key)
        if (services.files.exists(path)) return path
        return making.withLock {
            if (services.files.exists(path)) return@withLock path
            val style = StickerStyle.ofKey(key) ?: return@withLock null
            val started = TimeSource.Monotonic.markNow()
            val source = services.codec.pixels(assets.original(cut), MAX_SIDE) ?: return@withLock null
            assets.saveDerivative(cut, key, services.codec.bytes(StickerStyler.render(source, style), lossless = false))
            analytics.track("sticker.rendered", durationMs = started.elapsedNow().inWholeMilliseconds.toDouble()) {
                "finish" to style.finish
                "pixels" to source.argb.size
            }
            path
        }
    }

    companion object {
        private const val SEPARATOR = '~'
        const val MAX_SIDE = 1280
        fun isDerived(pictureId: String) = SEPARATOR in pictureId
    }
}
