package np.com.manjultamrakar.collector.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import np.com.manjultamrakar.collector.analytics.Level
import np.com.manjultamrakar.collector.analytics.error
import np.com.manjultamrakar.collector.analytics.track
import np.com.manjultamrakar.collector.editor.EditorState
import np.com.manjultamrakar.collector.library.LibraryState
import np.com.manjultamrakar.collector.model.DocumentAppearance
import np.com.manjultamrakar.collector.sharing.SharingState

sealed interface Screen {
    val name: String

    data object Library : Screen { override val name = "library" }
    data object Settings : Screen { override val name = "settings" }
    data object Diagnostics : Screen { override val name = "diagnostics" }
    data object Links : Screen { override val name = "links" }
    data object Licences : Screen { override val name = "licences" }
    class Editor(val editor: EditorState) : Screen { override val name = "editor" }
}

class AppState(private val graph: AppGraph) {
    var screen by mutableStateOf<Screen>(Screen.Library)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    val library = LibraryState(graph, this)
    val sharing = SharingState(graph, this)
    private var opening = false
    private var lastEditor: EditorState? = null

    suspend fun awaitImports() {
        lastEditor?.awaitImport()
        lastEditor?.live?.finish()
    }

    fun show(next: Screen) {
        if (next === screen) return
        val previous = screen
        screen = next
        graph.analytics.track("screen.shown") { token("name", next.name); token("from", previous.name) }
        if (previous is Screen.Editor) previous.editor.close()
        if (next is Screen.Library) library.reload()
    }

    fun openCollection(id: String, photos: List<PickedPhoto> = emptyList(), showAll: Boolean = false) {
        if (opening) return
        opening = true
        graph.scope.launch {
            try {
                awaitImports()
                val editor = withContext(graph.storage) { graph.documents.open(id)?.let { it to graph.documents.actorId } }
                    ?.let { (document, _) -> EditorState(graph, document) }
                if (editor == null) {
                    say("That collection is no longer here")
                    library.reload()
                } else {
                    lastEditor = editor
                    show(Screen.Editor(editor))
                    if (photos.isNotEmpty()) editor.importPhotos(photos)
                    if (showAll) graph.scope.launch {
                        withTimeoutOrNull(FIT_WITHIN_MS) { snapshotFlow { editor.camera.hasViewport }.first { it } } ?: return@launch
                        editor.fitAll()
                    }
                }
            } catch (e: Exception) {
                graph.analytics.error("document.open_failed", e, id)
                say("Couldn't open this collection")
            } finally {
                opening = false
            }
        }
    }

    fun receive(photos: List<PickedPhoto>) {
        val editor = (screen as? Screen.Editor)?.editor
        graph.analytics.track("photos.received") { "count" to photos.size; "into_open" to (editor != null) }
        if (editor != null) editor.importPhotos(photos) else library.create("Shared photos", DocumentAppearance(), photos)
    }

    fun say(text: String) { message = text }
    fun messageShown() { message = null }

    fun onStart() {
        (screen as? Screen.Editor)?.editor?.live?.resume()
    }

    fun onStop() {
        (screen as? Screen.Editor)?.editor?.live?.pause()
        (screen as? Screen.Editor)?.editor?.saveNow()
        graph.scope.launch { graph.analytics.flush() }
    }

    fun onLowMemory() {
        graph.analytics.track("app.low_memory", Level.WARN)
        graph.images.trim()
        if ((screen as? Screen.Editor)?.editor?.cutting == null) graph.scope.launch { graph.segmenter?.release() }
    }

    private companion object {
        const val FIT_WITHIN_MS = 5_000L
    }
}
