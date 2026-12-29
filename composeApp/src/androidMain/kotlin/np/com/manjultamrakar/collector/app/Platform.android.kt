package np.com.manjultamrakar.collector.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.ActivityNotFoundException
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import np.com.manjultamrakar.collector.analytics.Analytics
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.imaging.PixelImage
import np.com.manjultamrakar.collector.imaging.SubjectSegmenter
import np.com.manjultamrakar.collector.links.LinkAddress
import np.com.manjultamrakar.collector.storage.DatabaseFactory
import np.com.manjultamrakar.collector.storage.ImageInfo
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toOkioPath
import okio.source
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.max

actual val Dispatchers.IO: CoroutineDispatcher get() = Dispatchers.IO

actual val WHEEL_STEP = 64f

fun androidServices(context: Context, server: String? = null, engineNotice: (() -> String)? = null, segmenter: ((Analytics) -> SubjectSegmenter)? = null): PlatformServices {
    val app = context.applicationContext
    val memory = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).memoryClass
    return PlatformServices(
        databases = DatabaseFactory(app),
        files = FileSystem.SYSTEM,
        root = app.filesDir.toOkioPath(),
        codec = AndroidImageCodec,
        imageCacheBytes = (memory * 1024L * 1024 / 2).coerceIn(48L shl 20, 256L shl 20),
        debug = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
        version = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?",
        segmenter = segmenter,
        engineNotice = engineNotice,
        links = LinkAddress.serverOf(server)?.let { address ->
            LinkTools(
                address,
                copy = { app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", it)) },
                share = { link ->
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                    app.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
            )
        },
        shareFile = { path, mime ->
            val uri = FileProvider.getUriForFile(app, app.packageName + ".files", path.toFile())
            val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            send.clipData = ClipData.newRawUri(null, uri)
            val chooser = Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.packageManager.getLaunchIntentForPackage(app.packageName)?.component?.let { chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(it)) }
            app.startActivity(chooser)
        },
        saveImage = { path, mime -> saveToGallery(app, path, mime) },
    )
}

private fun saveToGallery(context: Context, path: Path, mime: String) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, path.name)
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Collector")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException("No gallery")
    try {
        val out = resolver.openOutputStream(uri) ?: throw IOException("Not writable")
        out.use { to -> path.toFile().inputStream().use { it.copyTo(to) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

object AndroidImageCodec : ImageCodec {
    override fun inspect(path: Path): ImageInfo? {
        val raw = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path.toString(), raw)
        val mime = raw.outMimeType ?: return null
        if (raw.outWidth <= 0 || raw.outHeight <= 0) return null
        val probe = decode(path, 64) ?: return null
        val turned = (raw.outWidth > raw.outHeight) != (probe.width > probe.height) && raw.outWidth != raw.outHeight
        return if (turned) ImageInfo(raw.outHeight, raw.outWidth, mime) else ImageInfo(raw.outWidth, raw.outHeight, mime)
    }

    override fun decode(path: Path, maxSide: Int, drawable: Boolean): ImageBitmap? = load(path, maxSide, readable = drawable || maxSide <= 512)?.asImageBitmap()

    private fun load(path: Path, maxSide: Int, readable: Boolean): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(path.toFile())) { decoder, info, _ ->
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val k = maxSide.toDouble() / longest
                decoder.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
            }
            decoder.allocator = if (readable) ImageDecoder.ALLOCATOR_SOFTWARE else ImageDecoder.ALLOCATOR_DEFAULT
        }
    } catch (_: IOException) {
        null
    }

    @Suppress("DEPRECATION")
    private val webp = if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    override fun encode(image: ImageBitmap, to: Path) {
        FileSystem.SYSTEM.write(to) { image.asAndroidBitmap().compress(webp, 86, outputStream()) }
    }

    override fun pixels(path: Path, maxSide: Int): PixelImage? {
        val bitmap = load(path, maxSide, readable = true) ?: return null
        val out = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(out, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return PixelImage(bitmap.width, bitmap.height, out).also { bitmap.recycle() }
    }

    private fun software(image: PixelImage) = Bitmap.createBitmap(image.argb, image.width, image.height, Bitmap.Config.ARGB_8888)
    override fun bitmap(image: PixelImage) = software(image).asImageBitmap()

    override fun bytes(image: PixelImage, lossless: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val bitmap = software(image)
        if (lossless) bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) else bitmap.compress(webp, 93, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    override fun portable(image: ImageBitmap, transparent: Boolean): EncodedImage {
        val out = ByteArrayOutputStream()
        val format = if (transparent) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        check(image.asAndroidBitmap().compress(format, 95, out)) { "Not encoded" }
        return EncodedImage(out.toByteArray(), transparent)
    }
}

fun AppGraph.installAndroidDiagnostics(context: Context) {
    val next = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        recordCrash(error)
        next?.uncaughtException(thread, error)
    }
    if (Build.VERSION.SDK_INT >= 30) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val last = manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull() ?: return
        val reason = when (last.reason) {
            ApplicationExitInfo.REASON_ANR -> "anr"
            ApplicationExitInfo.REASON_CRASH -> "crash"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native_crash"
            ApplicationExitInfo.REASON_LOW_MEMORY -> "low_memory"
            ApplicationExitInfo.REASON_USER_REQUESTED -> "user"
            ApplicationExitInfo.REASON_SIGNALED -> "signal"
            else -> "other_${last.reason}"
        }
        val bad = reason in setOf("anr", "crash", "native_crash", "low_memory")
        analytics.track("app.previous_exit", if (bad) Level.WARN else Level.INFO) {
            token("reason", reason)
            "memory_kb" to last.pss
        }
    }
}

@Composable
actual fun rememberPhotoPicker(onPicked: (List<PickedPhoto>) -> Unit): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    val callback by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) callback(uris.map { uri -> PickedPhoto { context.contentResolver.openInputStream(uri)?.source() } })
    }
    return remember(launcher) {
        { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
}

@Composable
actual fun rememberCollectionPicker(onPicked: (PickedFile) -> Unit): () -> Unit {
    val context = LocalContext.current.applicationContext
    val callback by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) callback(PickedFile { context.contentResolver.openInputStream(uri)?.source() })
    }
    return remember(launcher) { { launcher.launch(arrayOf("*/*")) } }
}

@Composable
actual fun rememberCamera(onCaptured: (PickedPhoto) -> Unit): (() -> Unit)? {
    val context = LocalContext.current.applicationContext
    val callback by rememberUpdatedState(onCaptured)
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = pending?.let(::File)
        pending = null
        if (taken && file != null) callback(PickedPhoto { file.source() }) else file?.delete()
    }
    return remember(launcher) {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) null else ({
            val folder = File(context.cacheDir, "captures").apply { mkdirs() }
            folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 3_600_000 }?.forEach { it.delete() }
            val file = File.createTempFile("photo", ".jpg", folder)
            pending = file.path
            try {
                launcher.launch(FileProvider.getUriForFile(context, context.packageName + ".files", file))
            } catch (_: ActivityNotFoundException) {
                pending = null
                file.delete()
            }
        })
    }
}

fun sharedPhotos(context: Context, intent: Intent): List<PickedPhoto> {
    if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
    if (intent.type?.startsWith("image/") != true) return emptyList()
    val app = context.applicationContext
    val clip = intent.clipData
    @Suppress("DEPRECATION")
    val uris = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri }
    else if (intent.action == Intent.ACTION_SEND) listOf(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
    else intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
    return uris.filterNotNull()
        .filter { it.scheme == "content" && it.authority?.substringAfter('@')?.startsWith(app.packageName) == false }
        .map { uri -> PickedPhoto { app.contentResolver.openInputStream(uri)?.source() } }
}

fun openedLink(intent: Intent): String? =
    intent.takeIf { it.action == Intent.ACTION_VIEW }?.data?.takeIf { (it.scheme == "https" || it.scheme == "http") && it.path.orEmpty().startsWith("/c/") }?.toString()

fun sharedCollection(context: Context, intent: Intent): PickedFile? {
    val app = context.applicationContext
    @Suppress("DEPRECATION")
    val uri = when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> if (intent.type?.startsWith("image/") == true) null else intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        else -> null
    }
    val authority = uri?.takeIf { it.scheme == "content" }?.authority?.substringAfter('@') ?: return null
    if (app.packageManager.resolveContentProvider(authority, 0)?.packageName == app.packageName) return null
    return PickedFile { app.contentResolver.openInputStream(uri)?.source() }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = BackHandler(enabled, onBack)

@Composable
actual fun wallpaperScheme(dark: Boolean): ColorScheme? {
    if (Build.VERSION.SDK_INT < 31) return null
    val context = LocalContext.current
    return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
}

@Composable
actual fun prefersReducedMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

@Composable
actual fun SystemBarIcons(dark: Boolean) {
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
}
