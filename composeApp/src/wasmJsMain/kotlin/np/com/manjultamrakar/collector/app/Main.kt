@file:OptIn(ExperimentalWasmJsInterop::class, ExperimentalComposeUiApi::class, ExperimentalResourceApi::class)

package np.com.manjultamrakar.collector.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import kotlin.js.Promise
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import np.com.manjultamrakar.collector.links.LinkAddress
import np.com.manjultamrakar.collector.resources.Res
import np.com.manjultamrakar.collector.resources.google_sans_flex
import np.com.manjultamrakar.collector.storage.BrowserStorage
import np.com.manjultamrakar.collector.storage.DatabaseFactory
import np.com.manjultamrakar.collector.storage.SavingProblem
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.preloadFont
import org.w3c.files.Blob

private fun waitForOtherTabs(onWait: () -> Unit): Promise<JsAny?> = js(
    """new Promise((done) => {
        const hold = () => { done(null); return new Promise(() => {}); };
        navigator.locks.request("collector", { ifAvailable: true }, (lock) => {
            if (lock) return hold();
            onWait();
            navigator.locks.request("collector", hold);
        });
    })""",
)

private fun keepStorage(): Unit = js("{ navigator.storage?.persist?.(); }")

private fun download(content: Blob, name: String, mime: String): Unit = js(
    """{
        const address = URL.createObjectURL(new Blob([content], { type: mime }));
        const link = document.createElement("a");
        link.href = address;
        link.download = name;
        link.click();
        setTimeout(() => URL.revokeObjectURL(address), 60000);
    }""",
)

private fun copyText(text: String): Unit = js("{ navigator.clipboard.writeText(text).catch(() => prompt('Copy this link', text)); }")

private fun shareText(text: String, otherwise: () -> Unit): Unit =
    js("{ if (navigator.share) navigator.share({ url: text }).catch(() => {}); else otherwise(); }")

private fun takeLink(): String? = js(
    """{
        const [, id, key] = location.hash.match(/^#\/c\/([\w-]{43})\/([12]\.[\w-]{43})$/) ?? [];
        if (!id) return null;
        history.replaceState(history.state, "", location.pathname);
        return location.origin + "/c/" + id + "#" + key;
    }""",
)

private fun listen(onHide: () -> Unit, onShow: () -> Unit, onLink: () -> Unit, isSaved: () -> Boolean, onKey: (String, Boolean) -> Boolean): Unit = js(
    """{
        document.addEventListener("visibilitychange", () => { if (document.hidden) onHide(); else onShow(); });
        addEventListener("hashchange", () => onLink());
        addEventListener("pagehide", () => onHide());
        addEventListener("beforeunload", (event) => { onHide(); if (!isSaved()) event.preventDefault(); });
        addEventListener("wheel", (event) => { if (event.ctrlKey || event.metaKey) event.preventDefault(); }, { passive: false });
        addEventListener("keydown", (event) => {
            if (/^(INPUT|TEXTAREA)$/.test(event.composedPath()[0].tagName)) return;
            const isCommand = event.metaKey || event.ctrlKey;
            const name = isCommand ? "command+" + event.key.toLowerCase() : event.key;
            if (onKey(name, event.shiftKey)) event.preventDefault();
        });
    }""",
)

private fun notice(id: String, text: String?) {
    document.getElementById(id)?.apply {
        textContent = text.orEmpty()
        if (text == null) setAttribute("hidden", "") else removeAttribute("hidden")
    }
}

private fun explain(problem: SavingProblem?) = when (problem) {
    null -> null
    SavingProblem.FULL -> "Your latest changes aren't saved: this browser has no room left. Delete something or free up space, and keep this tab open."
    SavingProblem.FAILED -> "Your latest changes aren't saved: this browser refused to store them. Keep this tab open; Collector is trying again."
}

private fun AppGraph.onKey(name: String, shift: Boolean): Boolean {
    val editor = (state.screen as? Screen.Editor)?.editor ?: return false
    if (editor.tools.writing != null || editor.exporting != null || editor.cutting != null) return false
    when (name) {
        "command+z" -> if (shift) editor.redo() else editor.undo("keyboard")
        "command+y" -> editor.redo()
        "Delete", "Backspace" -> if (editor.selection.isEmpty()) return false else editor.delete()
        else -> return false
    }
    return true
}

private fun graph(storage: BrowserStorage): AppGraph {
    lateinit var graph: AppGraph
    graph = AppGraph(
        PlatformServices(
            databases = DatabaseFactory(storage),
            files = storage.files,
            root = storage.root,
            codec = SkiaImageCodec(storage.files),
            imageCacheBytes = 192L shl 20,
            debug = false,
            version = document.documentElement?.getAttribute("data-version") ?: "?",
            shareFile = { path, mime -> download(storage.blob(path), path.name, mime) },
            links = LinkAddress.serverOf(window.location.origin)?.let { server ->
                LinkTools(server, copy = ::copyText, share = { link -> shareText(link) { copyText(link); graph.state.say("Link copied") } })
            },
            downloads = true,
        ),
    )
    return graph
}

private fun start(storage: BrowserStorage): AppGraph {
    val graph = graph(storage)
    val photos = ArrayList<PickedPhoto>()
    val openLink = { takeLink()?.let(graph.state.sharing::startOpening) ?: Unit }
    openLink()
    BackStack.listen()
    listenForPhotos({ photos += photoOf(it) }) { graph.state.receive(photos.toList()); photos.clear() }
    listen(onHide = { graph.state.onStop(); storage.saveNow() }, onShow = graph.state::onStart, onLink = openLink, isSaved = { storage.isSaved }, onKey = graph::onKey)
    return graph
}

fun main() {
    val scope = MainScope()
    scope.launch {
        try {
            waitForOtherTabs { notice("message", "Collector is open in another tab. Close it there to use it here.") }.await<JsAny?>()
            notice("message", "Opening your collections…")
            val storage = BrowserStorage.open(scope) { notice("trouble", explain(it)) }
            keepStorage()
            ComposeViewport("app", { fontFallbackUrl = "${window.location.origin}/app/fonts/"; enableBrowserWindowInsets = true }) {
                val font by preloadFont(Res.font.google_sans_flex)
                if (font != null) {
                    val graph = remember { start(storage) }
                    LaunchedEffect(Unit) { document.getElementById("waiting")?.remove() }
                    CollectorApp(graph)
                }
            }
        } catch (e: Throwable) {
            notice("message", "Collector couldn't open its storage in this browser. Private windows often don't allow it.")
            throw e
        }
    }
}
