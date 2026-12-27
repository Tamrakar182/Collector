package np.com.manjultamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.imaging.PixelImage
import np.com.manjultamrakar.collector.imaging.SubjectSegmenter
import np.com.manjultamrakar.collector.storage.DatabaseFactory
import np.com.manjultamrakar.collector.storage.ImageInfo
import okio.FileSystem
import okio.Path
import okio.Source

expect val Dispatchers.IO: CoroutineDispatcher

expect val WHEEL_STEP: Float

class EncodedImage(val bytes: ByteArray, transparent: Boolean) {
    val mime = if (transparent) "image/png" else "image/jpeg"
    val extension = if (transparent) "png" else "jpg"
}

interface ImageCodec {
    fun inspect(path: Path): ImageInfo?

    fun decode(path: Path, maxSide: Int, drawable: Boolean = false): ImageBitmap?

    fun encode(image: ImageBitmap, to: Path)

    fun pixels(path: Path, maxSide: Int): PixelImage?

    fun bitmap(image: PixelImage): ImageBitmap

    fun bytes(image: PixelImage, lossless: Boolean): ByteArray

    fun portable(image: ImageBitmap, transparent: Boolean): EncodedImage
}

class LinkTools(val server: String, val copy: (String) -> Unit, val share: (String) -> Unit)

class PlatformServices(
    val databases: DatabaseFactory,
    val files: FileSystem,
    val root: Path,
    val codec: ImageCodec,
    val imageCacheBytes: Long,
    val debug: Boolean,
    val version: String,
    val shareFile: ((path: Path, mime: String) -> Unit)?,
    val saveImage: ((path: Path, mime: String) -> Unit)? = null,
    val segmenter: ((Analytics) -> SubjectSegmenter)? = null,
    val engineNotice: (() -> String)? = null,
    val links: LinkTools? = null,
    val downloads: Boolean = false,
)

class PickedPhoto(val open: () -> Source?)

class PickedFile(val open: () -> Source?)

@Composable
expect fun rememberPhotoPicker(onPicked: (List<PickedPhoto>) -> Unit): (() -> Unit)?

@Composable
expect fun rememberCollectionPicker(onPicked: (PickedFile) -> Unit): () -> Unit

@Composable
expect fun rememberCamera(onCaptured: (PickedPhoto) -> Unit): (() -> Unit)?

@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)

@Composable
expect fun wallpaperScheme(dark: Boolean): ColorScheme?

@Composable
expect fun prefersReducedMotion(): Boolean

@Composable
expect fun SystemBarIcons(dark: Boolean)
