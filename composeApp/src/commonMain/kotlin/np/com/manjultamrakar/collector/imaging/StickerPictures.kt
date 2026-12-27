package np.com.manjultamrakar.collector.imaging

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.PlatformServices
import np.com.manjultamrakar.collector.model.StickerStyle
import np.com.manjultamrakar.collector.storage.AssetStore
import okio.Path
import kotlin.time.TimeSource

class StickerPictures(private val assets: AssetStore, private val services: PlatformServices, private val analytics: Analytics) {
    private val making = Mutex()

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
