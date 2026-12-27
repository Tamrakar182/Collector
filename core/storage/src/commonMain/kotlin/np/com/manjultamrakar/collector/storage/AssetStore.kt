package np.com.manjultamrakar.collector.storage

import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.storage.db.CollectorDatabase
import okio.FileSystem
import okio.HashingSink
import okio.Path
import okio.Source
import okio.buffer
import okio.use
import kotlin.time.Clock

data class ImageInfo(val width: Int, val height: Int, val mime: String)

data class Asset(val id: String, val width: Int, val height: Int, val isNew: Boolean)

class StagedAsset(val id: String, val path: Path, val info: ImageInfo)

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
        files.list(incoming).forEach { files.delete(it) }
    }

    fun original(id: String): Path = originals / id
    fun thumbnail(id: String, size: Int): Path = thumbnails / "${id}_$size"

    fun derivative(id: String, variant: String): Path = derivatives / "${id}_$variant"

    fun saveDerivative(id: String, variant: String, bytes: ByteArray) {
        val temp = incoming / newId()
        files.write(temp) { write(bytes) }
        files.atomicMove(temp, derivative(id, variant))
    }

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

    fun <T> adopt(staged: List<StagedAsset>, commit: () -> T): T {
        val moved = ArrayList<String>()
        try {
            return db.transactionWithResult {
                for (asset in staged) {
                    if (!files.exists(original(asset.id))) {
                        moved += asset.id
                        files.atomicMove(asset.path, original(asset.id))
                    }
                    q.insertAsset(asset.id, asset.info.mime, asset.info.width.toLong(), asset.info.height.toLong(), files.metadata(original(asset.id)).size ?: 0, now())
                }
                commit()
            }
        } catch (e: Throwable) {
            for (id in moved) if (q.asset(id).executeAsOneOrNull() == null) files.delete(original(id), mustExist = false)
            throw e
        }
    }

    fun storedBytes(): Long = q.assetBytes().executeAsOne()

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
