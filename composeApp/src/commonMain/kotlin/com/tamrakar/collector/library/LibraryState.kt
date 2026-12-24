package com.tamrakar.collector.library

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.app.AppGraph
import com.tamrakar.collector.app.AppState
import com.tamrakar.collector.app.PickedPhoto
import com.tamrakar.collector.model.DocumentAppearance
import com.tamrakar.collector.storage.DocumentSummary
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Shelf(val label: String) { ALL("All"), FAVORITES("Favourites"), ARCHIVE("Archive"), TRASH("Trash") }

class LibraryState(private val graph: AppGraph, private val app: AppState) {
    /** Null until the first load finishes, so an empty state never flashes at startup. */
    var collections by mutableStateOf<List<DocumentSummary>?>(null)
        private set
    var shelf by mutableStateOf(Shelf.ALL)
    var query by mutableStateOf("")
    var searching by mutableStateOf(false)

    val visible by derivedStateOf {
        val words = query.trim()
        collections.orEmpty().filter {
            val onShelf = when (shelf) {
                Shelf.ALL -> !it.trashed && !it.archived
                Shelf.FAVORITES -> !it.trashed && it.favorite
                Shelf.ARCHIVE -> !it.trashed && it.archived
                Shelf.TRASH -> it.trashed
            }
            onShelf && (words.isEmpty() || it.title.contains(words, ignoreCase = true))
        }
    }

    init { reload() }

    fun reload() {
        graph.scope.launch { collections = withContext(graph.storage) { graph.documents.summaries() } }
    }

    fun create(title: String, appearance: DocumentAppearance, photos: List<PickedPhoto> = emptyList()) {
        graph.scope.launch {
            val id = withContext(graph.storage) { graph.documents.create(title.trim().ifEmpty { "Untitled" }, appearance) }
            app.openCollection(id, photos)
        }
    }

    fun rename(id: String, title: String) = change { graph.documents.rename(id, title.trim().ifEmpty { "Untitled" }) }
    fun setFavorite(id: String, on: Boolean) = change { graph.documents.setFavorite(id, on) }
    fun setArchived(id: String, on: Boolean) = change { graph.documents.setArchived(id, on) }
    fun setTrashed(id: String, on: Boolean) = change { graph.documents.setTrashed(id, on) }

    fun duplicate(item: DocumentSummary) = change {
        graph.documents.duplicate(item.id, "${item.title} copy")?.let {
            graph.covers.copy(item.id, it)
            graph.documents.previewSaved(it)
        }
    }

    fun deleteForever(ids: List<String>) = change {
        ids.forEach { graph.documents.delete(it); graph.covers.delete(it) }
        graph.assets.collectOrphans()
    }

    private fun change(block: () -> Unit) {
        graph.scope.launch {
            try {
                app.awaitImports()
                collections = withContext(graph.storage) { block(); graph.documents.summaries() }
            } catch (e: Exception) {
                graph.analytics.error("library.change_failed", e)
                app.say("That didn't work. Nothing was changed.")
            }
        }
    }
}
