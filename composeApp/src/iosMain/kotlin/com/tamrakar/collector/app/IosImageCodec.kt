@file:OptIn(ExperimentalForeignApi::class)

package com.tamrakar.collector.app

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.storage.ImageInfo
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import okio.FileSystem
import okio.Path
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFURLRef
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSDictionary
import platform.Foundation.NSNumber
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.ImageIO.CGImageSourceCopyPropertiesAtIndex
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithURL
import platform.ImageIO.CGImageSourceGetType
import platform.ImageIO.kCGImagePropertyOrientation
import platform.ImageIO.kCGImagePropertyPixelHeight
import platform.ImageIO.kCGImagePropertyPixelWidth
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize

/** Decodes with the system, which knows HEIC and EXIF orientation; encodes with Skia, which knows WebP. */
internal object IosImageCodec : ImageCodec {

    override fun inspect(path: Path): ImageInfo? {
        val source = source(path) ?: return null
        try {
            val type = CGImageSourceGetType(source) ?: return null
            @Suppress("UNCHECKED_CAST")
            val p = CFBridgingRelease(CGImageSourceCopyPropertiesAtIndex(source, 0u, null)) as? Map<Any?, Any?> ?: return null
            fun number(key: platform.CoreFoundation.CFStringRef?) = (p[key.text()] as? NSNumber)?.intValue
            val w = number(kCGImagePropertyPixelWidth) ?: return null
            val h = number(kCGImagePropertyPixelHeight) ?: return null
            // The header can be fine in a file that is cut short.
            CGImageRelease(thumbnail(source, 64) ?: return null)
            val turned = (number(kCGImagePropertyOrientation) ?: 1) >= 5
            val mime = when (val uti = type.text()) {
                "public.jpeg" -> "image/jpeg"
                "public.png" -> "image/png"
                "public.heic", "public.heif" -> "image/heic"
                "org.webmproject.webp" -> "image/webp"
                "com.compuserve.gif" -> "image/gif"
                else -> if (uti.isEmpty()) return null else "image/*"
            }
            return if (turned) ImageInfo(h, w, mime) else ImageInfo(w, h, mime)
        } finally {
            CFRelease(source)
        }
    }

    override fun decode(path: Path, maxSide: Int, drawable: Boolean): ImageBitmap? {
        val raw = read(path, maxSide) ?: return null
        return Image.makeRaster(raw.info(ColorAlphaType.PREMUL), raw.bytes, raw.width * 4).toComposeImageBitmap()
    }

    override fun pixels(path: Path, maxSide: Int): PixelImage? {
        val raw = read(path, maxSide) ?: return null
        val b = raw.bytes
        return PixelImage(raw.width, raw.height, IntArray(raw.width * raw.height) { i ->
            val a = b[i * 4 + 3].toInt() and 255
            if (a == 0) 0 else {
                fun channel(at: Int) = (((b[i * 4 + at].toInt() and 255) * 255 + a / 2) / a).coerceAtMost(255)
                (a shl 24) or (channel(2) shl 16) or (channel(1) shl 8) or channel(0)
            }
        })
    }

    override fun bitmap(image: PixelImage) = skia(image).toComposeImageBitmap()

    override fun bytes(image: PixelImage, lossless: Boolean): ByteArray =
        checkNotNull(skia(image).encodeToData(if (lossless) EncodedImageFormat.PNG else EncodedImageFormat.WEBP, if (lossless) 100 else 93)).bytes

    override fun portable(image: ImageBitmap, transparent: Boolean): EncodedImage {
        val format = if (transparent) EncodedImageFormat.PNG else EncodedImageFormat.JPEG
        val data = checkNotNull(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(format, 95)) { "Not encoded" }
        return EncodedImage(data.bytes, transparent)
    }

    override fun encode(image: ImageBitmap, to: Path) {
        val data = Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.WEBP, 86) ?: return
        FileSystem.SYSTEM.write(to) { write(data.bytes) }
    }

    /** BGRA bytes with premultiplied alpha. */
    private class Raw(val width: Int, val height: Int, val bytes: ByteArray) {
        fun info(alpha: ColorAlphaType) = org.jetbrains.skia.ImageInfo(width, height, ColorType.BGRA_8888, alpha)
    }

    private fun skia(image: PixelImage): Image {
        val bytes = ByteArray(image.argb.size * 4)
        for (i in image.argb.indices) {
            val c = image.argb[i]
            val a = c ushr 24
            fun channel(shift: Int) = (((c shr shift and 255) * a + 127) / 255).toByte()
            bytes[i * 4] = channel(0)
            bytes[i * 4 + 1] = channel(8)
            bytes[i * 4 + 2] = channel(16)
            bytes[i * 4 + 3] = a.toByte()
        }
        return Image.makeRaster(Raw(image.width, image.height, bytes).info(ColorAlphaType.PREMUL), bytes, image.width * 4)
    }

    private fun read(path: Path, maxSide: Int): Raw? {
        val source = source(path) ?: return null
        val image = try { thumbnail(source, maxSide) } finally { CFRelease(source) } ?: return null
        try {
            return draw(image)
        } finally {
            CGImageRelease(image)
        }
    }

    private fun draw(image: CGImageRef): Raw? {
        val w = CGImageGetWidth(image).toInt()
        val h = CGImageGetHeight(image).toInt()
        if (w <= 0 || h <= 0) return null
        val bytes = ByteArray(w * h * 4)
        val space = CGColorSpaceCreateDeviceRGB()
        val drawn = bytes.usePinned { pin ->
            val context = CGBitmapContextCreate(
                pin.addressOf(0), w.toULong(), h.toULong(), 8u, (w * 4).toULong(), space,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little,
            ) ?: return@usePinned false
            CGContextDrawImage(context, CGRectMake(.0, .0, w.toDouble(), h.toDouble()), image)
            CGContextRelease(context)
            true
        }
        CGColorSpaceRelease(space)
        return if (drawn) Raw(w, h, bytes) else null
    }

    private fun source(path: Path): platform.ImageIO.CGImageSourceRef? {
        val url = CFBridgingRetain(NSURL.fileURLWithPath(path.toString()))
        @Suppress("UNCHECKED_CAST")
        return CGImageSourceCreateWithURL(url as CFURLRef?, null).also { CFRelease(url) }
    }

    /** Upright, and never larger than the original. */
    private fun thumbnail(source: platform.ImageIO.CGImageSourceRef, maxSide: Int): CGImageRef? {
        val options = CFBridgingRetain(
            mapOf<Any?, Any?>(
                kCGImageSourceCreateThumbnailFromImageAlways.text() to true,
                kCGImageSourceCreateThumbnailWithTransform.text() to true,
                kCGImageSourceShouldCacheImmediately.text() to true,
                kCGImageSourceThumbnailMaxPixelSize.text() to maxSide,
            ) as NSDictionary,
        )
        @Suppress("UNCHECKED_CAST")
        return CGImageSourceCreateThumbnailAtIndex(source, 0u, options as CFDictionaryRef?).also { CFRelease(options) }
    }

    private fun platform.CoreFoundation.CFStringRef?.text(): String =
        if (this == null) "" else (CFBridgingRelease(platform.CoreFoundation.CFRetain(this)) as NSString).toString()
}
