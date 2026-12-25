package com.tamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import com.tamrakar.collector.analytics.Analytics
import com.tamrakar.collector.imaging.PixelImage
import com.tamrakar.collector.imaging.SubjectSegmenter
import com.tamrakar.collector.storage.DatabaseFactory
import com.tamrakar.collector.storage.ImageInfo
import okio.FileSystem
import okio.Path
import okio.Source

/** A finished image file, not yet written anywhere. */
class EncodedImage(val bytes: ByteArray, transparent: Boolean) {
    val mime = if (transparent) "image/png" else "image/jpeg"
    val extension = if (transparent) "png" else "jpg"
}

/** Image work that only the platform can do. Every call blocks; use a background dispatcher. */
interface ImageCodec {
    /** Size after EXIF orientation, or null if the file is not a readable image. */
    fun inspect(path: Path): ImageInfo?

    /** Decodes upright, subsampled so the longer side is at most [maxSide]. Ask for [drawable] to draw it into another image. */
    fun decode(path: Path, maxSide: Int, drawable: Boolean = false): ImageBitmap?

    /** Writes a compressed copy that keeps transparency. */
    fun encode(image: ImageBitmap, to: Path)

    /** Like [decode], for reading and changing pixels. */
    fun pixels(path: Path, maxSide: Int): PixelImage?

    fun bitmap(image: PixelImage): ImageBitmap

    /** A complete image file: PNG when [lossless], otherwise high-quality WebP. Both keep transparency. */
    fun bytes(image: PixelImage, lossless: Boolean): ByteArray

    /** A file any app can open: PNG when [transparent], otherwise JPEG. */
    fun portable(image: ImageBitmap, transparent: Boolean): EncodedImage
}

/** What each platform's entry point provides. */
class PlatformServices(
    val databases: DatabaseFactory,
    val files: FileSystem,
    val root: Path,
    val codec: ImageCodec,
    val imageCacheBytes: Long,
    val debug: Boolean,
    val version: String,
    /** Offers a file to other apps; null where that is not implemented yet. */
    val shareFile: ((path: Path, mime: String) -> Unit)?,
    /** Adds a picture to the phone's gallery; null where the share sheet offers that itself. Blocks, and throws on failure. */
    val saveImage: ((path: Path, mime: String) -> Unit)? = null,
    /** Makes the engine that finds things in photos; null leaves only the brushes. Must be cheap. */
    val segmenter: ((Analytics) -> SubjectSegmenter)? = null,
    /** Licences of what is compiled into that engine, where it is not part of the system. Blocks. */
    val engineNotice: (() -> String)? = null,
)

class PickedPhoto(val open: () -> Source?)

/** Opens the system photo picker, or null where importing is not implemented yet. */
@Composable
expect fun rememberPhotoPicker(onPicked: (List<PickedPhoto>) -> Unit): (() -> Unit)?

/** Opens the camera for one photo, or null where there is none. */
@Composable
expect fun rememberCamera(onCaptured: (PickedPhoto) -> Unit): (() -> Unit)?

@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

/** Colours from the user's wallpaper, or null where the system has none. */
@Composable
expect fun wallpaperScheme(dark: Boolean): ColorScheme?

@Composable
expect fun prefersReducedMotion(): Boolean

/** Keeps status and navigation bar icons readable over the current theme. */
@Composable
expect fun SystemBarIcons(dark: Boolean)
