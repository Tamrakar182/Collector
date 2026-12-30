package np.com.manjultamrakar.collector.imaging

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.app.IO
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.app.PickedPhoto
import np.com.manjultamrakar.collector.app.PlatformServices
import np.com.manjultamrakar.collector.storage.Asset
import np.com.manjultamrakar.collector.storage.AssetStore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

class ImportResult(val assets: List<Asset>, val failed: Int)

class PhotoImporter(
    private val assets: AssetStore,
    private val services: PlatformServices,
    private val analytics: Analytics,
) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    suspend fun import(photos: List<PickedPhoto>, onProgress: (Int) -> Unit = {}): ImportResult {
        val started = TimeSource.Monotonic.markNow()
        val done = ArrayList<Asset>()
        photos.forEachIndexed { i, photo ->
            withContext(dispatcher) { importOne(photo) }?.let { done += it }
            onProgress(i + 1)
        }
        val failed = photos.size - done.size
        analytics.track(
            "photos.imported", if (failed > 0) Level.WARN else Level.INFO,
            durationMs = started.elapsedNow().inWholeMilliseconds.toDouble(),
        ) {
            "count" to done.size
            "failed" to failed
        }
        return ImportResult(done, failed)
    }

    private fun importOne(photo: PickedPhoto): Asset? = try {
        photo.open()?.let { source -> assets.import(source, services.codec::inspect) }?.also(::thumbnails)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        analytics.error("photo.import_failed", e)
        null
    }

    suspend fun keep(image: PixelImage, lossless: Boolean, thumbnails: Boolean): Asset = withContext(dispatcher) {
        val bytes = services.codec.bytes(image, lossless)
        val asset = assets.import(okio.Buffer().write(bytes), services.codec::inspect) ?: error("Unreadable after encoding")
        if (thumbnails) thumbnails(asset)
        asset
    }

    suspend fun prepare(assets: List<Asset>) = assets.forEach { withContext(dispatcher) { thumbnails(it) } }

    private fun thumbnails(asset: Asset) {
        for (level in ImageCache.LAST_THUMBNAIL downTo 0) {
            val size = ImageCache.LEVELS[level]
            val path = assets.thumbnail(asset.id, size)
            if (services.files.exists(path)) continue
            val bitmap = services.codec.decode(assets.original(asset.id), size) ?: return
            val unfinished = path.parent!! / "${path.name}.part"
            services.codec.encode(bitmap, unfinished)
            services.files.atomicMove(unfinished, path)
        }
    }
}
