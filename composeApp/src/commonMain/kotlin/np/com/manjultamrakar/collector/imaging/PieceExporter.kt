package np.com.manjultamrakar.collector.imaging

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.span
import np.com.manjultamrakar.collector.app.PlatformServices
import np.com.manjultamrakar.collector.model.ElementContent
import np.com.manjultamrakar.collector.model.PhotoContent
import np.com.manjultamrakar.collector.model.StickerContent
import np.com.manjultamrakar.collector.storage.AssetStore
import np.com.manjultamrakar.collector.storage.newId
import okio.Path
import kotlin.math.max
import kotlin.math.min
import kotlin.time.Clock

data class ExportLook(val frame: ExportFrame, val margin: Float, val background: Long?)

class ExportSource(val path: Path, val width: Int, val height: Int, val preview: ImageBitmap)

class ExportedPiece(val path: Path, val mime: String)

class PieceExporter(
    private val assets: AssetStore,
    private val pictures: StickerPictures,
    private val services: PlatformServices,
    private val analytics: Analytics,
) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val folder = services.root / "exports" / "pieces"

    fun canExport(content: ElementContent?) = content is PhotoContent || content is StickerContent

    suspend fun open(content: ElementContent): ExportSource? = withContext(dispatcher) {
        val path = when (content) {
            is PhotoContent -> assets.original(content.assetId)
            is StickerContent -> pictures.file(content.pictureId)
            else -> null
        } ?: return@withContext null
        val info = services.codec.inspect(path) ?: return@withContext null
        services.codec.decode(path, PREVIEW_SIDE)?.let { ExportSource(path, info.width, info.height, it) }
    }

    suspend fun export(source: ExportSource, look: ExportLook, documentId: String): ExportedPiece = withContext(dispatcher) {
        analytics.span("piece.export", documentId, { "width" to look.frame.width; "height" to look.frame.height }) {
            val picture = draw(source, look)
            val image = services.codec.portable(picture, transparent = look.background == null && !isSolid(picture))
            services.files.createDirectories(folder)
            removeOld()
            val path = folder / "collector-${newId().take(8)}.${image.extension}"
            services.files.write(path) { write(image.bytes) }
            ExportedPiece(path, image.mime)
        }
    }

    private fun draw(source: ExportSource, look: ExportLook): ImageBitmap {
        val at = look.frame.place(source.width, source.height, look.margin)
        val size = IntSize(at.right - at.left, at.bottom - at.top)
        val piece = checkNotNull(services.codec.decode(source.path, max(size.width, size.height), drawable = true)) { "Unreadable" }
        val picture = ImageBitmap(look.frame.width, look.frame.height)
        val canvas = Canvas(picture)
        look.background?.let { argb ->
            canvas.drawRect(0f, 0f, picture.width.toFloat(), picture.height.toFloat(), Paint().apply { color = Color(argb) })
        }
        val paint = Paint().apply { filterQuality = FilterQuality.High; isAntiAlias = false }
        canvas.drawImageRect(piece, IntOffset.Zero, IntSize(piece.width, piece.height), IntOffset(at.left, at.top), size, paint)
        return picture
    }

    private fun isSolid(image: ImageBitmap): Boolean {
        val rows = 64
        val strip = IntArray(image.width * rows)
        for (y in 0 until image.height step rows) {
            val count = min(rows, image.height - y)
            image.readPixels(strip, 0, y, image.width, count)
            for (i in 0 until count * image.width) if (strip[i] ushr 24 != 255) return false
        }
        return true
    }

    private fun removeOld() {
        val limit = Clock.System.now().toEpochMilliseconds() - KEEP_MS
        for (file in services.files.list(folder)) {
            if ((services.files.metadataOrNull(file)?.lastModifiedAtMillis ?: 0) < limit) services.files.delete(file, mustExist = false)
        }
    }

    private companion object {
        const val PREVIEW_SIDE = 1024
        const val KEEP_MS = 60L * 60 * 1000
    }
}
