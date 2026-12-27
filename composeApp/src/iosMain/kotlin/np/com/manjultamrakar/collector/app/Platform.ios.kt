package np.com.manjultamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import np.com.manjultamrakar.collector.links.LinkAddress
import np.com.manjultamrakar.collector.storage.DatabaseFactory
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO as nativeIO
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import kotlin.experimental.ExperimentalNativeApi

actual val Dispatchers.IO: CoroutineDispatcher get() = nativeIO

actual val WHEEL_STEP = 1f

@OptIn(ExperimentalNativeApi::class)
private val graph by lazy {
    val support = NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).first() as String
    AppGraph(
        PlatformServices(
            databases = DatabaseFactory(),
            files = FileSystem.SYSTEM,
            root = support.toPath() / "collector",
            codec = IosImageCodec,
            imageCacheBytes = 128L shl 20,
            debug = Platform.isDebugBinary,
            version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "?",
            shareFile = { path, _ -> share(NSURL.fileURLWithPath(path.toString())) },
            segmenter = { VisionSegmenter() },
            links = LinkAddress.serverOf(NSBundle.mainBundle.objectForInfoDictionaryKey("CollectorServer") as? String)?.let { server ->
                LinkTools(server, copy = { UIPasteboard.generalPasteboard.string = it }, share = { share(it) })
            },
        ),
    )
}

@OptIn(ExperimentalForeignApi::class)
private fun share(item: Any) {
    val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().flatMap { it.windows.filterIsInstance<UIWindow>() }
    var host = (windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController ?: return
    while (true) host = host.presentedViewController ?: break
    val sheet = UIActivityViewController(listOf(item), null)
    sheet.popoverPresentationController?.let {
        it.sourceView = host.view
        it.sourceRect = host.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, .0, .0) }
        it.permittedArrowDirections = 0u
    }
    host.presentViewController(sheet, animated = true, completion = null)
}

@Suppress("unused", "FunctionName")
fun MainViewController(): UIViewController = ComposeUIViewController { CollectorApp(graph) }

@Suppress("unused")
fun appBecameActive() = graph.state.onStart()

@Suppress("unused")
fun appWentAway() = graph.state.onStop()

@Suppress("unused")
fun openCollection(url: NSURL) {
    if (url.scheme == "https") return graph.state.sharing.startOpening(url.absoluteString.orEmpty())
    val path = url.path?.toPath() ?: return
    graph.state.sharing.import(PickedFile { temporarySource(path) })
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
actual fun wallpaperScheme(dark: Boolean): ColorScheme? = null

@Composable
actual fun prefersReducedMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()

@Composable
actual fun SystemBarIcons(dark: Boolean) = Unit
