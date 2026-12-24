package com.tamrakar.collector.storage

import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.storage.db.CollectorDatabase
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.Source
import okio.buffer
import okio.use
import kotlin.time.Clock

data class ImageInfo(val width: Int, val height: Int, val mime: String)

data class Asset(val id: String, val width: Int, val height: Int, val isNew: Boolean)

/**
 * Original files, stored once per distinct content: the id is the SHA-256 of the bytes. Nothing is
 * removed while any retained operation, including one that deleted the element, still mentions it.
 */
class AssetStore(
    private val db: CollectorDatabase,
    private val files: FileSystem,
    root: Path,
    private val analytics: Analytics = Analytics.None,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val q = db.collectorQueries
    private val originals = root / "originals"
    private val thumbnails = root / "thumbnails"
    private val derivatives = root / "derivatives"
    private val incoming = root / "incoming"

    init {
        listOf(originals, thumbnails, derivatives, incoming).forEach(files::createDirectories)
        // Leftovers from an import the process did not live to finish.
        files.list(incoming).forEach { files.delete(it) }
    }

    fun original(id: String): Path = originals / id
    fun thumbnail(id: String, size: Int): Path = thumbnails / "${id}_$size"

    /** A picture made from [id], such as a styled sticker. Can be deleted and made again at any time. */
    fun derivative(id: String, variant: String): Path = derivatives / "${id}_$variant"

    /** Puts a finished derivative in place all at once, so a half-written one is never seen. */
    fun saveDerivative(id: String, variant: String, bytes: ByteArray) {
        val temp = incoming / newId()
        files.write(temp) { write(bytes) }
        files.atomicMove(temp, derivative(id, variant))
    }

    /** Copies [source] in. [inspect] reads the finished file and returns null if it is no image. */
    fun import(source: Source, inspect: (Path) -> ImageInfo?): Asset? {
        val temp = incoming / newId()
        try {
            val sink = HashingSink.sha256(files.sink(temp))
            source.use { s -> sink.buffer().use { it.writeAll(s) } }
            val id = sink.hash.hex()
            q.asset(id).executeAsOneOrNull()?.let {
                if (files.exists(original(id))) {
                    analytics.track("asset.reused") { "bytes" to it.bytes }
                    return Asset(id, it.width.toInt(), it.height.toInt(), isNew = false)
                }
            }
            val info = inspect(temp) ?: return null
            val bytes = files.metadata(temp).size ?: 0
            files.atomicMove(temp, original(id))
            q.insertAsset(id, info.mime, info.width.toLong(), info.height.toLong(), bytes, now())
            analytics.track("asset.imported") {
                "bytes" to bytes
                "width" to info.width
                "height" to info.height
            }
            return Asset(id, info.width, info.height, isNew = true)
        } finally {
            files.delete(temp, mustExist = false)
        }
    }

    fun storedBytes(): Long = q.assetBytes().executeAsOne()

    /** Deletes assets no history refers to. Recent ones are spared: their operation may be on its way. */
    fun collectOrphans(): Int {
        val orphans = q.orphanAssets(now() - GRACE_MS).executeAsList()
        for (id in orphans) {
            q.deleteAsset(id)
            files.delete(original(id), mustExist = false)
            for (folder in listOf(thumbnails, derivatives)) {
                files.list(folder).filter { it.name.startsWith(id) }.forEach { files.delete(it, mustExist = false) }
            }
        }
        analytics.track("asset.orphans_removed") { "count" to orphans.size }
        return orphans.size
    }

    companion object {
        const val GRACE_MS = 60L * 60 * 1000
    }
}
