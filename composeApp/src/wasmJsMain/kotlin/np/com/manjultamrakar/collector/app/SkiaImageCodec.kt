package np.com.manjultamrakar.collector.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import kotlin.math.max
import np.com.manjultamrakar.collector.imaging.PixelImage
import np.com.manjultamrakar.collector.storage.ImageInfo
import okio.FileSystem
import okio.IOException
import okio.Path
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Codec
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.impl.use

internal class SkiaImageCodec(private val files: FileSystem) : ImageCodec {
    private fun read(path: Path): ByteArray? = if (files.exists(path)) files.read(path) { readByteArray() } else null

    private fun image(bytes: ByteArray): Image? = try {
        Image.makeFromEncoded(bytes)
    } catch (_: IllegalArgumentException) {
        null
    }

    override fun inspect(path: Path): ImageInfo? {
        val bytes = read(path) ?: return null
        val format = try {
            Data.makeFromBytes(bytes).use { data -> Codec.makeFromData(data).use { it.encodedImageFormat } }
        } catch (_: IllegalArgumentException) {
            return null
        }
        val mime = when (format) {
            EncodedImageFormat.JPEG -> "image/jpeg"
            EncodedImageFormat.PNG -> "image/png"
            EncodedImageFormat.WEBP -> "image/webp"
            EncodedImageFormat.GIF -> "image/gif"
            else -> "image/*"
        }
        val size = image(bytes)?.use { it.width to it.height } ?: return null
        load(bytes, PROBE)?.close() ?: return null
        return ImageInfo(size.first, size.second, mime)
    }

    private fun load(bytes: ByteArray, maxSide: Int): Bitmap? = image(bytes)?.use { image ->
        val scale = minOf(1.0, maxSide.toDouble() / max(image.width, image.height))
        val bitmap = Bitmap()
        val width = max(1, (image.width * scale).toInt())
        val height = max(1, (image.height * scale).toInt())
        if (!bitmap.allocPixels(info(width, height, ColorAlphaType.PREMUL))) throw IOException("Not enough memory")
        bitmap.erase(0)
        Canvas(bitmap).use {
            it.drawImageRect(
                image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()),
                FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true,
            )
        }
        bitmap
    }

    private fun info(width: Int, height: Int, alpha: ColorAlphaType) =
        org.jetbrains.skia.ImageInfo(width, height, ColorType.BGRA_8888, alpha, ColorSpace.sRGB)

    override fun decode(path: Path, maxSide: Int, drawable: Boolean): ImageBitmap? = read(path)?.let { load(it, maxSide) }?.asComposeImageBitmap()

    override fun pixels(path: Path, maxSide: Int): PixelImage? {
        val bitmap = read(path)?.let { load(it, maxSide) } ?: return null
        val b = checkNotNull(bitmap.readPixels(info(bitmap.width, bitmap.height, ColorAlphaType.UNPREMUL)))
        return PixelImage(bitmap.width, bitmap.height, IntArray(bitmap.width * bitmap.height) { i ->
            (b[i * 4 + 3].toInt() shl 24) or (b[i * 4 + 2].toInt() and 255 shl 16) or (b[i * 4 + 1].toInt() and 255 shl 8) or (b[i * 4].toInt() and 255)
        }).also { bitmap.close() }
    }

    private fun skia(image: PixelImage): Bitmap {
        val bytes = ByteArray(image.argb.size * 4)
        image.argb.forEachIndexed { i, v ->
            bytes[i * 4] = v.toByte()
            bytes[i * 4 + 1] = (v shr 8).toByte()
            bytes[i * 4 + 2] = (v shr 16).toByte()
            bytes[i * 4 + 3] = (v shr 24).toByte()
        }
        return Bitmap().apply { check(installPixels(info(image.width, image.height, ColorAlphaType.UNPREMUL), bytes, image.width * 4)) }
    }

    override fun bitmap(image: PixelImage): ImageBitmap = skia(image).asComposeImageBitmap()

    private fun encoded(bitmap: Bitmap, format: EncodedImageFormat, quality: Int): ByteArray =
        Image.makeFromBitmap(bitmap).use { image -> checkNotNull(image.encodeToData(format, quality)) { "Not encoded" }.use { it.bytes } }

    override fun encode(image: ImageBitmap, to: Path) {
        val bytes = encoded(image.asSkiaBitmap(), EncodedImageFormat.WEBP, 86)
        files.write(to) { write(bytes) }
    }

    override fun bytes(image: PixelImage, lossless: Boolean): ByteArray =
        encoded(skia(image), if (lossless) EncodedImageFormat.PNG else EncodedImageFormat.WEBP, if (lossless) 100 else 93)

    override fun portable(image: ImageBitmap, transparent: Boolean) =
        EncodedImage(encoded(image.asSkiaBitmap(), if (transparent) EncodedImageFormat.PNG else EncodedImageFormat.JPEG, 95), transparent)

    private companion object { const val PROBE = 64 }
}
