package com.tamrakar.collector.rendering

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.tamrakar.collector.analytics.error
import com.tamrakar.collector.analytics.span
import com.tamrakar.collector.app.AppGraph
import com.tamrakar.collector.canvas.Camera
import com.tamrakar.collector.canvas.unionBounds
import com.tamrakar.collector.imaging.ImageCache
import com.tamrakar.collector.model.DocumentState
import com.tamrakar.collector.imaging.StickerPictures
import com.tamrakar.collector.model.StickerContent
import okio.Path

/** Draws a collection's real contents into a small transparent image for the library. */
class CoverRenderer(private val graph: AppGraph) {
    private val folder = graph.services.root / "previews"

    // Its own instance: the editor's renderer belongs to the main thread.
    private val renderer = CanvasRenderer(graph.registry, builtInRenderers())

    fun path(id: String): Path = folder / id

    /** Runs on the storage dispatcher. A failed cover is logged and never blocks anything. */
    suspend fun save(state: DocumentState) = try {
        graph.analytics.span("cover.render", state.id, { "elements" to state.elements.size }) {
            graph.services.files.createDirectories(folder)
            val shown = state.drawOrder().filter { it.visible }.takeLast(MAX_ELEMENTS)
            val bounds = shown.unionBounds()
            if (bounds == null) {
                graph.services.files.delete(path(state.id), mustExist = false)
            } else {
                val image = ImageBitmap(SIZE, SIZE)
                val camera = Camera(viewportWidth = SIZE.toDouble(), viewportHeight = SIZE.toDouble())
                    .fitting(bounds, Camera.Insets(.0, .0, .0, .0), Double.MAX_VALUE)
                val loaded = HashMap<String, ImageBitmap?>()
                for (e in shown) {
                    val id = (graph.registry.decode(e) as? StickerContent)?.pictureId ?: continue
                    if (StickerPictures.isDerived(id) && id !in loaded) loaded[id] = graph.pictures.file(id)?.let { graph.services.codec.decode(it, ImageCache.LEVELS[1]) }
                }
                val scope = ElementScope(
                    Canvas(image),
                    images = { id, pixels ->
                        loaded.getOrPut(id) {
                            val size = ImageCache.LEVELS[if (pixels > ImageCache.LEVELS[0]) 1 else 0]
                            graph.services.codec.decode(graph.assets.thumbnail(id, size), size)
                        }
                    },
                    placeholder = Color.Gray.copy(alpha = .3f),
                    outline = Color.Gray,
                )
                shown.forEach { renderer.drawElement(scope, camera, it) }
                graph.services.codec.encode(image, path(state.id))
            }
            graph.documents.previewSaved(state.id)
        }
    } catch (e: kotlin.coroutines.cancellation.CancellationException) {
        throw e
    } catch (e: Exception) {
        graph.analytics.error("cover.failed", e, state.id)
    }

    fun delete(id: String) = graph.services.files.delete(path(id), mustExist = false)

    fun copy(from: String, to: String) {
        if (graph.services.files.exists(path(from))) graph.services.files.copy(path(from), path(to))
    }

    private companion object {
        const val SIZE = 640
        const val MAX_ELEMENTS = 300
    }
}
