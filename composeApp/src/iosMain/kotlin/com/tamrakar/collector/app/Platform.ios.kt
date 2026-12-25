package com.tamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import com.tamrakar.collector.storage.DatabaseFactory
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import okio.FileSystem
import okio.Path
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
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import kotlin.experimental.ExperimentalNativeApi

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
            shareFile = { path, _ -> share(path) },
            segmenter = { VisionSegmenter() },
        ),
    )
}

/** The system share sheet, which also offers saving pictures to Photos. */
@OptIn(ExperimentalForeignApi::class)
private fun share(path: Path) {
    val windows = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().flatMap { it.windows.filterIsInstance<UIWindow>() }
    var host = (windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull())?.rootViewController ?: return
    while (true) host = host.presentedViewController ?: break
    val sheet = UIActivityViewController(listOf(NSURL.fileURLWithPath(path.toString())), null)
    // An iPad shows it as a popover, which must point at something.
    sheet.popoverPresentationController?.let {
        it.sourceView = host.view
        it.sourceRect = host.view.bounds.useContents { CGRectMake(size.width / 2, size.height / 2, .0, .0) }
        it.permittedArrowDirections = 0u
    }
    host.presentViewController(sheet, animated = true, completion = null)
}

@Suppress("unused", "FunctionName") // Called from Swift.
fun MainViewController(): UIViewController = ComposeUIViewController { CollectorApp(graph) }

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

@Composable
actual fun wallpaperScheme(dark: Boolean): ColorScheme? = null

@Composable
actual fun prefersReducedMotion(): Boolean = UIAccessibilityIsReduceMotionEnabled()

@Composable
actual fun SystemBarIcons(dark: Boolean) = Unit
