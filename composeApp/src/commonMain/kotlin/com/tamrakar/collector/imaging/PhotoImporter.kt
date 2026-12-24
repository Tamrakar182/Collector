package com.tamrakar.collector.imaging

import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.app.PickedPhoto
import com.tamrakar.collector.app.PlatformServices
import com.tamrakar.collector.storage.Asset
import com.tamrakar.collector.storage.AssetStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource

class ImportResult(val assets: List<Asset>, val failed: Int)

/** Copies picked photos in and prepares their thumbnails. */
class PhotoImporter(
    private val assets: AssetStore,
    private val services: PlatformServices,
    private val analytics: Analytics,
) {
    // One at a time: full-size decodes are the largest allocations in the app.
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

    /** Keeps a picture this app made. [thumbnails] is for those that will be drawn. */
    suspend fun keep(image: PixelImage, lossless: Boolean, thumbnails: Boolean): Asset = withContext(dispatcher) {
        val bytes = services.codec.bytes(image, lossless)
        val asset = assets.import(okio.Buffer().write(bytes), services.codec::inspect) ?: error("Unreadable after encoding")
        if (thumbnails) thumbnails(asset)
        asset
    }

    private fun thumbnails(asset: Asset) {
        for (level in ImageCache.LAST_THUMBNAIL downTo 0) {
            val size = ImageCache.LEVELS[level]
            val path = assets.thumbnail(asset.id, size)
            if (services.files.exists(path)) continue
            val bitmap = services.codec.decode(assets.original(asset.id), size) ?: return
            services.codec.encode(bitmap, path)
        }
    }
}
