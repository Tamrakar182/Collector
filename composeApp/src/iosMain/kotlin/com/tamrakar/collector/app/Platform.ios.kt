package com.tamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.ComposeUIViewController
import com.tamrakar.collector.storage.DatabaseFactory
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.SYSTEM
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSBundle
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIAccessibilityIsReduceMotionEnabled
import platform.UIKit.UIViewController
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
            shareFile = null,
            segmenter = { VisionSegmenter() },
        ),
    )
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
