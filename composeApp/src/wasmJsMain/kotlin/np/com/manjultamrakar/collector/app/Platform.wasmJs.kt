@file:OptIn(ExperimentalWasmJsInterop::class)

package np.com.manjultamrakar.collector.app

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

actual val Dispatchers.IO: CoroutineDispatcher get() = Dispatchers.Default

actual val WHEEL_STEP = 1f

private fun pushEntry(): Unit = js("history.pushState({ collector: true }, '')")
private fun listenForBack(onBack: () -> Unit, canGoBack: () -> Boolean): Unit = js(
    """{
        addEventListener("popstate", () => onBack());
        addEventListener("keydown", (event) => { if (event.key === "Escape" && !event.isComposing && !event.defaultPrevented && canGoBack()) history.back(); });
    }""",
)
private fun wantsLessMotion(): Boolean = js("matchMedia('(prefers-reduced-motion: reduce)').matches")

internal object BackStack {
    private val handlers = ArrayList<() -> Unit>()
    private var hasEntry = false

    fun listen() = listenForBack(
        onBack = {
            hasEntry = false
            handlers.lastOrNull()?.invoke()
            settle()
        },
        canGoBack = { hasEntry && handlers.isNotEmpty() },
    )

    fun add(handler: () -> Unit) {
        handlers += handler
        settle()
    }

    fun remove(handler: () -> Unit) {
        handlers -= handler
        settle()
    }

    private fun settle() {
        if (handlers.isEmpty() || hasEntry) return
        hasEntry = true
        pushEntry()
    }
}

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    val callback by rememberUpdatedState(onBack)
    if (enabled) DisposableEffect(Unit) {
        val handler = { callback() }
        BackStack.add(handler)
        onDispose { BackStack.remove(handler) }
    }
}

@Composable
actual fun wallpaperScheme(dark: Boolean): ColorScheme? = null

@Composable
actual fun prefersReducedMotion(): Boolean = remember { wantsLessMotion() }

@Composable
actual fun SystemBarIcons(dark: Boolean) = Unit
