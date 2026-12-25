package com.tamrakar.collector.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tamrakar.collector.analytics.Level
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.track
import com.tamrakar.collector.editor.EditorState
import com.tamrakar.collector.library.LibraryState
import com.tamrakar.collector.model.DocumentAppearance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    val name: String

    data object Library : Screen { override val name = "library" }
    data object Settings : Screen { override val name = "settings" }
    data object Diagnostics : Screen { override val name = "diagnostics" }
    data object Licences : Screen { override val name = "licences" }
    class Editor(val editor: EditorState) : Screen { override val name = "editor" }
}

/** Navigation and anything else that must survive the activity being recreated. */
class AppState(private val graph: AppGraph) {
    var screen by mutableStateOf<Screen>(Screen.Library)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    val library = LibraryState(graph, this)
    private var opening = false
    private var lastEditor: EditorState? = null

    /** An import keeps going after its editor closes; nothing else may edit until it is done. */
    suspend fun awaitImports() { lastEditor?.awaitImport() }

    fun show(next: Screen) {
        if (next === screen) return
        val previous = screen
        screen = next
        graph.analytics.track("screen.shown") { token("name", next.name); token("from", previous.name) }
        if (previous is Screen.Editor) previous.editor.close()
        if (next is Screen.Library) library.reload()
    }

    fun openCollection(id: String, photos: List<PickedPhoto> = emptyList()) {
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
                }
            } catch (e: Exception) {
                graph.analytics.error("document.open_failed", e, id)
                say("Couldn't open this collection")
            } finally {
                opening = false
            }
        }
    }

    /** Photos shared from another app: onto the open canvas, or into a collection of their own. */
    fun receive(photos: List<PickedPhoto>) {
        val editor = (screen as? Screen.Editor)?.editor
        graph.analytics.track("photos.received") { "count" to photos.size; "into_open" to (editor != null) }
        if (editor != null) editor.importPhotos(photos) else library.create("Shared photos", DocumentAppearance(), photos)
    }

    fun say(text: String) { message = text }
    fun messageShown() { message = null }

    /** The app is leaving the foreground and may not come back. */
    fun onStop() {
        (screen as? Screen.Editor)?.editor?.saveNow()
        graph.scope.launch { graph.analytics.flush() }
    }

    fun onLowMemory() {
        graph.analytics.track("app.low_memory", Level.WARN)
        graph.images.trim()
        if ((screen as? Screen.Editor)?.editor?.cutting == null) graph.scope.launch { graph.segmenter?.release() }
    }
}
